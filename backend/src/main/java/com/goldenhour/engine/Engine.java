package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityJson;
import com.goldenhour.city.CityProperties;
import com.goldenhour.intake.Saved;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The threads: workers take events from Postgres, and a ticker fires timers, retries and the inbox
 * sweep. Everything they need is in the database, so stopping at any point loses nothing.
 */
@Component
class Engine implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(Engine.class);
    private static final int WORKERS = 6;
    private static final int CASE_THREADS = 4;
    private static final Duration NEGLECTED_AFTER = Duration.ofMinutes(2);

    private static final String CLAIM = """
            SELECT e.id, e.run_key, e.kind, e.payload, e.attempts FROM inbox_events e
            JOIN runs r ON r.run_key = e.run_key
            WHERE e.processed_at IS NULL AND e.next_try_at <= now() AND r.city_url = ?
            ORDER BY e.id LIMIT 1 FOR UPDATE OF e SKIP LOCKED""";

    private final DataSource dataSource;
    private final CityProperties cityProperties;
    private final EngineProperties settings;
    private final Runs runs;
    private final Cases cases;
    private final ActionLog actions;
    private final Timers timers;
    private final Processor processor;
    private final CaseRunner runner;
    private final Connector connector;
    private final CatchUp catchUp;
    private final Counters counters;

    private final Semaphore wake = new Semaphore(0);
    // Only to avoid queueing the same job twice.
    private final Set<Object> queued = ConcurrentHashMap.newKeySet();
    private final List<Thread> workers = new ArrayList<>();
    private ScheduledExecutorService ticker;
    private ExecutorService cityCalls;
    private ExecutorService caseRuns;
    private volatile boolean running;

    Engine(DataSource dataSource, CityClient city, CityProperties cityProperties, EngineProperties settings,
           Runs runs, Cases cases, ActionLog actions, Timers timers, Processor processor, CaseRunner runner,
           Connector connector, CatchUp catchUp, Counters counters) {
        this.dataSource = dataSource;
        this.cityProperties = cityProperties;
        this.settings = settings;
        this.runs = runs;
        this.cases = cases;
        this.actions = actions;
        this.timers = timers;
        this.processor = processor;
        this.runner = runner;
        this.connector = connector;
        this.catchUp = catchUp;
        this.counters = counters;
        city.onBankDown(runId -> {
            if (runId != null) {
                runs.latest(runId).ifPresent(r -> counters.increment(r.runKey(), Counters.BANK_DOWN_RETRIES));
            }
        });
    }

    @Override
    public void start() {
        actions.markAllAbandoned();
        runs.active().forEach(run -> counters.increment(run.runKey(), Counters.RESTARTS));
        running = true;
        cityCalls = Executors.newVirtualThreadPerTaskExecutor();
        caseRuns = Executors.newFixedThreadPool(CASE_THREADS);
        for (int i = 0; i < WORKERS; i++) {
            workers.add(Thread.ofPlatform().name("worker-" + i).start(this::work));
        }
        ticker = Executors.newSingleThreadScheduledExecutor();
        ticker.execute(() -> safely("start-up sweep", () -> {
            sweep();
            runs.active().forEach(run -> cases.open(run.runKey()).forEach(this::runSoon));
        }));
        long tick = settings.tick().toMillis();
        ticker.scheduleWithFixedDelay(() -> safely("tick", this::tick), tick, tick, TimeUnit.MILLISECONDS);
        long sweep = settings.catchUpEvery().toMillis();
        ticker.scheduleWithFixedDelay(() -> safely("sweep", this::sweep), sweep, sweep, TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        running = false;
        ticker.shutdownNow();
        workers.forEach(Thread::interrupt);
        cityCalls.shutdownNow();
        caseRuns.shutdownNow();
        try {
            for (Thread worker : workers) {
                worker.join(Duration.ofSeconds(3));
            }
            cityCalls.awaitTermination(3, TimeUnit.SECONDS);
            caseRuns.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        workers.clear();
        queued.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @EventListener
    void onSaved(Saved saved) {
        if (!running) {
            return;
        }
        wake.release();
        if (saved.kind().equals("BANK_JOINED")) {
            connect(new Connector.Pending(saved.runKey(), saved.bank()));
        }
        if (saved.gap()) {
            submit(cityCalls, "inbox " + saved.runKey(), () -> catchUp.read(saved.runKey()));
        }
    }

    private void tick() {
        for (Run run : runs.active()) {
            connector.pending(run).forEach(this::connect);
            timers.fireDue(run).forEach(this::runSoon);
            actions.casesWithDueWork(run.runKey()).forEach(this::runSoon);
        }
    }

    private void sweep() {
        for (Run run : runs.active()) {
            submit(cityCalls, "inbox " + run.runKey(), () -> {
                catchUp.read(run.runKey());
                cases.neglected(run.runKey(), NEGLECTED_AFTER).forEach(this::runSoon);
            });
        }
    }

    private void connect(Connector.Pending pending) {
        submit(cityCalls, pending, () -> connector.connect(pending));
    }

    private void runSoon(CaseRef ref) {
        submit(caseRuns, ref, () -> runner.run(ref));
    }

    private void submit(ExecutorService executor, Object job, Runnable work) {
        if (!queued.add(job)) {
            return;
        }
        try {
            executor.execute(() -> {
                // Removed first, so a signal that arrives while we work queues one more pass.
                queued.remove(job);
                safely("job", work);
            });
        } catch (RejectedExecutionException e) {
            queued.remove(job);
        }
    }

    private void work() {
        while (running) {
            try {
                if (!processNext()) {
                    wake.tryAcquire(200, TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                log.error("worker failed: {}", e.getClass().getSimpleName());
                pause();
            }
        }
    }

    /** Claims one event; the row stays locked until its work is done, and comes back if we die. */
    private boolean processNext() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement claim = connection.prepareStatement(CLAIM)) {
                claim.setString(1, cityProperties.url());
                try (ResultSet row = claim.executeQuery()) {
                    if (!row.next()) {
                        connection.rollback();
                        return false;
                    }
                    finish(connection, row.getLong("id"), row.getString("run_key"), row.getString("kind"),
                            CityJson.MAPPER.readTree(row.getString("payload")), row.getInt("attempts"));
                }
            }
            connection.commit();
            return true;
        }
    }

    private void finish(Connection connection, long id, String runKey, String kind, JsonNode event, int attempts)
            throws Exception {
        String sql = "UPDATE inbox_events SET processed_at = now() WHERE id = ?";
        try {
            processor.process(runKey, kind, event);
        } catch (RuntimeException e) {
            log.warn("run {} event {} ({}) failed, will retry: {}", runKey, id, kind, e.getClass().getSimpleName());
            sql = "UPDATE inbox_events SET attempts = attempts + 1, next_try_at = now() + interval '1 second' * "
                    + Math.min(1 << Math.min(attempts, 5), 30) + " WHERE id = ?";
        }
        try (PreparedStatement update = connection.prepareStatement(sql)) {
            update.setLong(1, id);
            update.executeUpdate();
        }
    }

    private static void safely(String what, Runnable work) {
        try {
            work.run();
        } catch (Exception e) {
            // Class name only: a message may quote data.
            log.error("{} failed: {}", what, e.getClass().getSimpleName());
        }
    }

    private static void pause() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

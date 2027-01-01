package com.goldenhour.engine;

import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The one reply to a message that needs no case. Saved before it is sent. */
@Component
public class DirectReplies {
    private static final Logger log = LoggerFactory.getLogger(DirectReplies.class);
    private static final String KEY = "DIRECT";

    private final JdbcClient db;
    private final CityClient city;

    DirectReplies(JdbcClient db, CityClient city) {
        this.db = db;
        this.city = city;
    }

    private record Row(long id, String text, String state) {
    }

    /** True when this message already has its reply. One that is still waiting is sent now. */
    public boolean resend(Run run, String messageId) {
        Optional<Row> row = db.sql("""
                        SELECT id, text, state FROM replies
                        WHERE run_key = ? AND case_id IS NULL AND message_id = ? AND intent_key = ?""")
                .params(run.runKey(), messageId, KEY).query(Row.class).optional();
        row.filter(r -> r.state().equals("PLANNED")).ifPresent(r -> deliver(run, messageId, r));
        return row.isPresent();
    }

    /** Throws when the city may still take it later, so that the message is handled again. */
    public void send(Run run, String messageId, String text) {
        db.sql("""
                        INSERT INTO replies (run_key, intent_key, message_id, text) VALUES (?, ?, ?, ?)
                        ON CONFLICT (run_key, message_id, intent_key) WHERE case_id IS NULL DO NOTHING""")
                .params(run.runKey(), KEY, messageId, text).update();
        resend(run, messageId);
    }

    private void deliver(Run run, String messageId, Row row) {
        String state = "DONE";
        try {
            city.reply(run.runId(), messageId, row.text());
        } catch (CityException e) {
            log.warn("run {} reply row {}: {}", run.runKey(), row.id(), e.code());
            if (e.uncertain() || Sender.retryLater(e.code())) {
                throw e;
            }
            state = "REJECTED";
        }
        db.sql("UPDATE replies SET state = ?, at = ? WHERE id = ?").params(state, run.cityNow(), row.id()).update();
    }
}

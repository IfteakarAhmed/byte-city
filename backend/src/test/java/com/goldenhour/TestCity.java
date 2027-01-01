package com.goldenhour;

import com.goldenhour.decide.Claim;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Holder;
import com.goldenhour.decide.OtherReport;
import com.goldenhour.decide.Story;
import com.goldenhour.decide.TheftCase;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Ledger;
import com.goldenhour.trace.Theft;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** An invented city for tests. The bank follows from the first two letters of an account id. */
public final class TestCity {
    public static final OffsetDateTime NIGHT = OffsetDateTime.parse("2027-02-10T22:00:00+06:00");
    public static final String VICTIM = "BC-9000";
    private static final Map<String, String> BANKS =
            Map.of("BC", "BCB", "DW", "DOEL", "NB", "NEON", "OH", "OHB", "SK", "SKY", "CA", "CASH");

    private record Pay(String ref, OffsetDateTime at, String from, String to, long amount) {
    }

    private record Facts(String type, long opening, LocalDate opened, List<Holder.Month> months,
                         OffsetDateTime simChangedAt, Set<String> samePhoneAs) {
    }

    private final Map<String, Facts> accounts = new LinkedHashMap<>();
    private final List<Pay> pays = new ArrayList<>();
    private final List<Theft> thefts = new ArrayList<>();
    private final Set<String> unconnected = new HashSet<>();
    private final Set<String> universities = new HashSet<>();
    private final List<FreezeState> freezes = new ArrayList<>();
    private final List<OtherReport> reports = new ArrayList<>();
    private final List<Evidence> evidence = new ArrayList<>();
    private Story story = new Story(Story.Kind.THEFT, true);
    private Claim claim = new Claim(null, null, null, null);
    private boolean ownerConfirmed = true;
    private OffsetDateTime now;

    public TestCity() {
        account(VICTIM, "SALARY", 900_000, 40_000, 40_000, 40_000);
        pay(NIGHT.minusMonths(1), VICTIM, "OH-9999", 3_000);
    }

    public static String bank(String account) {
        return BANKS.get(account.substring(0, 2));
    }

    public static OffsetDateTime minute(int minute) {
        return NIGHT.plusMinutes(minute);
    }

    /** An account that is years old. monthlyIn are its earlier months, and about as much went out. */
    public TestCity account(String id, String type, long opening, long... monthlyIn) {
        List<Holder.Month> months = new ArrayList<>();
        for (int i = 0; i < monthlyIn.length; i++) {
            YearMonth month = YearMonth.from(NIGHT).minusMonths(i + 1L);
            months.add(new Holder.Month(month, monthlyIn[i], monthlyIn[i] * 97 / 100, 12));
        }
        accounts.put(id, new Facts(type, opening, LocalDate.of(2020, 5, 4), months, null, Set.of()));
        return this;
    }

    public TestCity opened(String id, LocalDate day) {
        Facts f = accounts.get(id);
        accounts.put(id, new Facts(f.type, f.opening, day, f.months, f.simChangedAt, f.samePhoneAs));
        return this;
    }

    /** One month long ago with only a few transfers, and nothing since. */
    public TestCity hardlyUsed(String id, int transfers) {
        Facts f = accounts.get(id);
        List<Holder.Month> months = List.of(new Holder.Month(YearMonth.from(NIGHT).minusMonths(5), 4_000, 3_900, transfers));
        accounts.put(id, new Facts(f.type, f.opening, f.opened, months, f.simChangedAt, f.samePhoneAs));
        return this;
    }

    public TestCity simChanged(String id, OffsetDateTime at) {
        Facts f = accounts.get(id);
        accounts.put(id, new Facts(f.type, f.opening, f.opened, f.months, at, f.samePhoneAs));
        return this;
    }

    public TestCity samePhone(String id, String other) {
        Facts f = accounts.get(id);
        accounts.put(id, new Facts(f.type, f.opening, f.opened, f.months, f.simChangedAt, Set.of(other)));
        return this;
    }

    public TestCity unconnected(String bank) {
        unconnected.add(bank);
        return this;
    }

    public TestCity university(String id) {
        universities.add(id);
        return this;
    }

    public String pay(OffsetDateTime at, String from, String to, long amount) {
        String ref = "TX-T" + (pays.size() + 1);
        pays.add(new Pay(ref, at, from, to, amount));
        return ref;
    }

    public String pay(int minute, String from, String to, long amount) {
        return pay(minute(minute), from, to, amount);
    }

    public String steal(int minute, String to, long amount) {
        return steal(minute, VICTIM, to, amount);
    }

    public String steal(int minute, String from, String to, long amount) {
        String ref = pay(minute, from, to, amount);
        thefts.add(new Theft(ref, minute(minute), amount, from, to, bank(to)));
        return ref;
    }

    public TestCity freeze(FreezeState f) {
        freezes.add(f);
        return this;
    }

    public TestCity reportedBy(String otherVictim, String ref, String account) {
        reports.add(new OtherReport(otherVictim, Set.of(ref), Set.of(account)));
        return this;
    }

    public TestCity holding(String id, EvidenceKind kind, String account, Long amount) {
        evidence.add(new Evidence(id, kind, account, amount));
        return this;
    }

    public TestCity statement() {
        return holding("ST-1", EvidenceKind.STATEMENT, null, null);
    }

    public TestCity story(Story.Kind kind, Boolean fitsTrick) {
        story = new Story(kind, fitsTrick);
        return this;
    }

    public TestCity claims(Claim newClaim) {
        claim = newClaim;
        return this;
    }

    public TestCity ownerNotConfirmed() {
        ownerConfirmed = false;
        return this;
    }

    public TestCity now(int minute) {
        now = minute(minute);
        return this;
    }

    public List<Theft> thefts() {
        return List.copyOf(thefts);
    }

    public OffsetDateTime now() {
        return now != null ? now : pays.stream().map(Pay::at).max(OffsetDateTime::compareTo).orElseThrow().plusMinutes(1);
    }

    public Ledger ledger(String id) {
        boolean connected = !unconnected.contains(bank(id));
        List<Entry> entries = new ArrayList<>();
        long balance = accounts.containsKey(id) ? accounts.get(id).opening : 0;
        for (Pay p : pays) {
            boolean in = p.to.equals(id);
            if (in || p.from.equals(id)) {
                balance += in ? p.amount : -p.amount;
                String other = in ? p.from : p.to;
                entries.addFirst(new Entry(p.ref, p.at, in ? Entry.Direction.IN : Entry.Direction.OUT, p.amount, other,
                        bank(other), connected ? null : dealtBefore(p)));
            }
        }
        if (!connected) {
            entries.removeIf(e -> e.at().isBefore(NIGHT.minusHours(12)));
        }
        return new Ledger(id, bank(id), connected ? balance : null, entries);
    }

    private boolean dealtBefore(Pay p) {
        return pays.subList(0, pays.indexOf(p)).stream().anyMatch(o ->
                Set.of(o.from, o.to).equals(Set.of(p.from, p.to)));
    }

    public Holder holder(String id) {
        Facts f = accounts.get(id);
        YearMonth month = YearMonth.from(NIGHT);
        List<Pay> thisMonth = pays.stream().filter(p -> YearMonth.from(p.at).equals(month)).toList();
        long in = thisMonth.stream().filter(p -> p.to.equals(id)).mapToLong(Pay::amount).sum();
        long out = thisMonth.stream().filter(p -> p.from.equals(id)).mapToLong(Pay::amount).sum();
        List<Holder.Month> months = new ArrayList<>(f.months);
        months.add(new Holder.Month(month, in, out, thisMonth.size()));
        return new Holder(id, bank(id), f.type, unconnected.contains(bank(id)) ? null : "C-of-" + id, f.opened, months,
                f.simChangedAt, f.samePhoneAs);
    }

    public TheftCase theftCase() {
        Map<String, Ledger> ledgers = new HashMap<>();
        Map<String, Holder> holders = new HashMap<>();
        accounts.keySet().forEach(id -> {
            ledgers.put(id, ledger(id));
            holders.put(id, holder(id));
        });
        return new TheftCase("C-of-" + thefts.stream().findFirst().map(Theft::fromAccount).orElse(VICTIM),
                ownerConfirmed, story, claim, thefts(), ledgers, holders, freezes, reports, evidence, universities, now());
    }
}

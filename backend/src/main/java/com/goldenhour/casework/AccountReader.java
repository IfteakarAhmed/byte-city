package com.goldenhour.casework;

import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.decide.Holder;
import com.goldenhour.rules.CityTime;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Ledger;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Reads one account and its transfers from the city. */
@Component
class AccountReader {
    private static final int PAGE = 200;
    private static final int MOST_PAGES = 3;
    private static final Pattern UNIVERSITY = Pattern.compile("university|college|বিশ্ববিদ্যালয়|কলেজ",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final CityClient city;

    AccountReader(CityClient city) {
        this.city = city;
    }

    /** phone is only for comparing accounts with each other. It is never saved. */
    record Read(Ledger ledger, Holder holder, String owner, String phone, boolean university, List<CityData.Freeze> freezes) {
        @Override
        public String toString() {
            return "Read[" + holder.accountId() + "]";
        }
    }

    /** since: when the theft began. At an unconnected bank only later payments out need to be followed. */
    Read read(String runId, String accountId, OffsetDateTime since) {
        CityData.Account account = city.account(runId, accountId);
        boolean full = account.balance() != null;
        List<Entry> entries = transfers(runId, accountId).stream()
                .map(t -> entry(runId, t, !full && !t.at().isBefore(since))).toList();
        Holder holder = new Holder(accountId, account.bank(), account.type(), account.customerId(), account.opened(),
                account.monthly().stream().map(m -> new Holder.Month(YearMonth.parse(m.month()), m.in(), m.out(),
                        m.count())).toList(),
                simChanged(account.simChanged()), java.util.Set.of());
        return new Read(new Ledger(accountId, account.bank(), account.balance(), entries), holder, account.owner(),
                account.phone(), account.owner() != null && UNIVERSITY.matcher(account.owner()).find(),
                account.visibleFreezes());
    }

    private List<CityData.AccountTransfer> transfers(String runId, String accountId) {
        List<CityData.AccountTransfer> all = new ArrayList<>();
        OffsetDateTime until = null;
        for (int page = 0; page < MOST_PAGES; page++) {
            var next = city.accountTransfers(runId, accountId, null, until).transfers();
            all.addAll(next);
            if (next.size() < PAGE || next.getLast().at().equals(until)) {
                break;
            }
            until = next.getLast().at();
        }
        return all;
    }

    private Entry entry(String runId, CityData.AccountTransfer t, boolean askWhere) {
        Entry.Direction direction = Entry.Direction.valueOf(t.dir());
        boolean hidden = t.other() == null && !Entry.CASH.equals(t.otherBank()) && direction == Entry.Direction.OUT;
        String other = hidden && askWhere ? city.transfer(runId, t.ref()).toAccount() : t.other();
        return new Entry(t.ref(), t.at(), direction, t.amount(), other, t.otherBank(), t.dealtBefore());
    }

    private static OffsetDateTime simChanged(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > 10 ? OffsetDateTime.parse(value) : CityTime.startOf(LocalDate.parse(value));
    }
}

package com.goldenhour.casework;

import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Level;
import com.goldenhour.decide.Signal;
import com.goldenhour.explain.Words;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.trace.Place;
import com.goldenhour.trace.Trace;
import java.util.List;
import java.util.stream.Collectors;

/** Our decisions in sentences for a bank officer. No names, phone numbers or message text. */
final class Report {
    private Report() {
    }

    static String title(Decision d, String bank) {
        String where = d.accountId() == null ? "" : Words.accountAt(d.accountId(), bank);
        String amount = Words.tk(d.amount());
        return switch (d.action()) {
            case FREEZE -> d.ready() ? "Freeze " + amount + " in " + where
                    : "Freeze " + amount + " in " + where + " as soon as we have " + list(d.missing());
            case RELEASE -> "Release the freeze of " + amount + " in " + where;
            case KEEP -> d.amount() > 0 ? "Keep the freeze of " + amount + " in " + where
                    : "Wait for the bank's answer about the freeze in " + where;
            case CONFIRM -> d.ready() ? "Make the freeze of " + amount + " in " + where + " permanent"
                    : "Confirm the freeze of " + amount + " in " + where + " as soon as we have " + list(d.missing());
            case RENEW -> "Extend the temporary freeze of " + amount + " in " + where;
            case WATCH -> "Watch " + where + ", no freeze yet";
            case PROTECT -> "Leave " + where + " alone";
            case NOTHING_LEFT -> "Nothing left to freeze in " + where;
            case ASK -> "Ask the caller before we decide";
            case REJECT -> "Do not act on this report";
            case REFUSE_RELEASE -> "Keep the money in " + where + " frozen";
        };
    }

    /** In a closed case nothing is still going to happen, so a plan must not read like a fact. */
    private static String atTheEnd(Decision d, String bank) {
        String where = Words.accountAt(d.accountId(), bank);
        return switch (d.action()) {
            case FREEZE -> "We wanted to freeze " + Words.tk(d.amount()) + " in " + where + ", but it was not done in time";
            case KEEP -> d.amount() > 0 ? title(d, bank) : "No freeze is active in " + where;
            default -> title(d, bank);
        };
    }

    /** The reason, and how sure we are of the holder. */
    static String reason(Decision d) {
        return d.level() == null ? d.reason() + "." : d.reason() + ". " + level(d.level()) + " (" + d.score() + " points).";
    }

    private static String level(Level level) {
        return switch (level) {
            case HIGH -> "Strong signs of fraud";
            case MEDIUM -> "Some signs of fraud";
            case LOW -> "Few signs of fraud";
        };
    }

    static String list(List<EvidenceKind> kinds) {
        return kinds.stream().map(k -> switch (k) {
            case TRACE -> "a trace of the payment";
            case ACCOUNT_CHECK -> "an account check";
            case STATEMENT -> "the caller's statement";
            case APPROVAL -> "the bank's approval";
            case POLICE_REPORT -> "a police report that matches our records";
        }).collect(Collectors.joining(" and "));
    }

    static String toBank(Facts f, List<Decision> decisions, Closer.Result result) {
        if (result == Closer.Result.DUPLICATE) {
            return "Another case of tonight already covers this payment, so we did nothing here.";
        }
        Trace trace = f.outcome().trace();
        if (trace.loss() == 0) {
            String nothing = "The bank records show no transfer that fits this report, so we did nothing.";
            return f.doubts().isEmpty() ? nothing : nothing + " " + String.join(". ", f.doubts()) + ".";
        }
        StringBuilder out = new StringBuilder();
        out.append(Words.tk(trace.loss())).append(" was reported stolen. ").append(Words.tk(Closer.saved(f)))
                .append(" is frozen for good. ").append(Words.tk(trace.cashedOut())).append(" was taken out as cash.\n");
        for (Decision d : decisions) {
            String bank = trace.place(d.accountId()).map(Place::bank).orElse(null);
            out.append("- ").append(atTheEnd(d, bank)).append(". ").append(reason(d));
            if (d.documentId() != null) {
                out.append(" Rule: ").append(d.documentId()).append('.');
            }
            if (!d.signals().isEmpty()) {
                out.append(" Signs: ").append(d.signals().stream().map(Signal::text).collect(Collectors.joining("; "))).append('.');
            }
            out.append('\n');
        }
        for (OwnFreeze o : f.freezes()) {
            if (o.holds() && !o.permanentlyActive()) {
                out.append("- ").append(Words.tk(o.state().amount())).append(" in ")
                        .append(Words.accountAt(o.state().accountId(), o.bank()))
                        .append(" was held, but the freeze could not be confirmed, so it will not last.\n");
            } else if (o.state().status() == FreezeState.Status.REQUESTED
                    || o.state().status() == FreezeState.Status.STARTING) {
                out.append("- We asked to freeze ").append(Words.tk(o.state().amount())).append(" in ")
                        .append(Words.accountAt(o.state().accountId(), o.bank()))
                        .append(", but the freeze was not active when we closed the case. Please check it.\n");
            }
        }
        List<String> unsure = java.util.stream.Stream.concat(decisions.stream().flatMap(d -> d.unsure().stream()),
                f.doubts().stream()).distinct().toList();
        if (!unsure.isEmpty()) {
            out.append("What we were unsure about: ").append(String.join("; ", unsure)).append('.');
        }
        return out.toString().strip();
    }
}

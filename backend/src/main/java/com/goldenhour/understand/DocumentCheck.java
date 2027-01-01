package com.goldenhour.understand;

import com.goldenhour.trace.Theft;
import java.util.List;

/** Compares a file with the bank records. Pure. */
public final class DocumentCheck {
    public enum Result {MATCH, MISMATCH, NOT_FOUND}

    private DocumentCheck() {
    }

    /**
     * Anything the file states that the records contradict is a mismatch. It matches when it names one of the
     * transfers, or states the amount together with one of the accounts.
     */
    public static Result compare(DocumentFields file, List<Theft> thefts) {
        if (thefts.isEmpty()) {
            return Result.NOT_FOUND;
        }
        long total = thefts.stream().mapToLong(Theft::amount).sum();
        boolean id = thefts.stream().anyMatch(t -> file.transactionIds().contains(t.ref()));
        boolean amount = file.amounts().stream()
                .anyMatch(a -> a == total || thefts.stream().anyMatch(t -> t.amount() == a));
        boolean from = thefts.stream().anyMatch(t -> t.fromAccount().equals(file.fromAccount()));
        boolean to = thefts.stream().anyMatch(t -> t.toAccount().equals(file.toAccount()));
        boolean contradicts = !file.transactionIds().isEmpty() && !id || !file.amounts().isEmpty() && !amount
                || !file.fromAccount().isEmpty() && !from || !file.toAccount().isEmpty() && !to;
        if (contradicts) {
            return Result.MISMATCH;
        }
        return id || amount && (from || to) ? Result.MATCH : Result.NOT_FOUND;
    }
}

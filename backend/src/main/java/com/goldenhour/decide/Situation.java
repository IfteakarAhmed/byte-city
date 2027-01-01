package com.goldenhour.decide;

import java.time.OffsetDateTime;

/**
 * Everything the score of one holder is made of. hop is 0 in a release request, where there is no victim.
 * paidByVictim: the victim paid this holder before tonight, on any hop. A null field is something we could not see.
 */
record Situation(Holder holder, int hop, long received, long leftFast, History.Dealing dealing,
                 Boolean largestInMonths, Boolean fitsTrick, boolean otherVictim, boolean paidByHigh,
                 int firstTimeSenders, boolean regularPattern, boolean phoneOnTrail, boolean toUniversity,
                 Boolean ordinarySize, Boolean paidByVictim, OffsetDateTime now) {
}

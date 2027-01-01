package com.goldenhour.decide;

import com.goldenhour.rules.Evidence;
import com.goldenhour.trace.Ledger;
import com.goldenhour.trace.Theft;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All saved facts of one theft case. thefts are the reported transfers that exist in bank records.
 * ledgers must include the victim's account and go back months at a connected bank, because "never paid
 * before" is read from them. universities are accounts known to belong to a university or college.
 */
public record TheftCase(String victimId, boolean ownerConfirmed, Story story, Claim claim, List<Theft> thefts,
                        Map<String, Ledger> ledgers, Map<String, Holder> holders, List<FreezeState> freezes,
                        List<OtherReport> otherReports, List<Evidence> evidence, Set<String> universities,
                        OffsetDateTime now) {
}

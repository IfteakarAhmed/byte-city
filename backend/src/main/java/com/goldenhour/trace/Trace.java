package com.goldenhour.trace;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Where the stolen money is now. Held at all places + cashedOut + outOfSight = loss, always.
 * toLookUp are accounts that hold a real share of the loss and whose transfers we have not read yet.
 */
public record Trace(long loss, List<Place> places, long cashedOut, long outOfSight, List<Flow> flows,
                    Set<String> toLookUp, List<String> notes) {

    public long held() {
        return places.stream().mapToLong(Place::held).sum();
    }

    public Optional<Place> place(String accountId) {
        return places.stream().filter(p -> p.accountId().equals(accountId)).findFirst();
    }
}

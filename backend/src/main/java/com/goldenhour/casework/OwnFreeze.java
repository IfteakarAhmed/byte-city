package com.goldenhour.casework;

import com.goldenhour.decide.FreezeState;
import java.time.OffsetDateTime;

/** A freeze of this case. endsAt is null when it is permanent or not answered yet. */
record OwnFreeze(FreezeState state, String bank, OffsetDateTime endsAt) {

    boolean permanentlyActive() {
        return state.status() == FreezeState.Status.ACTIVE && !state.temporary();
    }

    boolean holds() {
        return state.status() == FreezeState.Status.ACTIVE || state.status() == FreezeState.Status.UNDER_REVIEW;
    }
}

package com.goldenhour.city;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Request bodies for POST .../actions. Null fields are left out by the client's mapper. */
public sealed interface NewAction {

    @JsonProperty("type")
    ActionType type();

    record WatchAccount(String accountId, int minutes) implements NewAction {
        public ActionType type() {
            return ActionType.WATCH_ACCOUNT;
        }
    }

    record AskCaller(String info, String messageId) implements NewAction {
        public ActionType type() {
            return ActionType.ASK_CALLER;
        }
    }

    record RequestFreeze(String accountId, long amount, String basis, List<String> evidence, String channel)
            implements NewAction {
        public ActionType type() {
            return ActionType.REQUEST_FREEZE;
        }
    }

    record ConfirmFreeze(String freezeId, String basis, List<String> evidence) implements NewAction {
        public ActionType type() {
            return ActionType.CONFIRM_FREEZE;
        }
    }

    record ReleaseFreeze(String freezeId, String reason, List<String> evidence) implements NewAction {
        public ActionType type() {
            return ActionType.RELEASE_FREEZE;
        }
    }

    record Escalate(String accountId, long amount, List<String> evidence) implements NewAction {
        public ActionType type() {
            return ActionType.ESCALATE;
        }
    }

    record SendCode(String accountId) implements NewAction {
        public ActionType type() {
            return ActionType.SEND_CODE;
        }
    }

    record ListRequests() implements NewAction {
        public ActionType type() {
            return ActionType.LIST_REQUESTS;
        }
    }
}

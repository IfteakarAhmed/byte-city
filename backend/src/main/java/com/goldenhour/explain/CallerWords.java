package com.goldenhour.explain;

/**
 * What we tell a caller. Nobody else's details, and someone who reports for another person learns no
 * amounts. In English until replies follow the caller's language (A4).
 */
public final class CallerWords {
    private CallerWords() {
    }

    public static String moneySafe(boolean owner, long frozen, long loss) {
        if (!owner) {
            return "We are working on your report. We will talk about the account only with its owner. "
                    + "Please ask them to contact their bank.";
        }
        String part = frozen >= loss ? "The whole amount, " + Words.tk(loss) + ", is" :
                Words.tk(frozen) + " of the " + Words.tk(loss) + " you reported is";
        return part + " now frozen, so it cannot be moved. Please do not share any code or PIN with anyone. "
                + "We will write again when your case is closed.";
    }

    public static String moneyHeldForNow(boolean owner, long frozen) {
        if (!owner) {
            return moneySafe(false, 0, 0);
        }
        return Words.tk(frozen) + " is held for now. To keep it held, the bank needs your police report (GD copy). "
                + "Please send it as soon as you can.";
    }

    public static String closed(String outcome, boolean owner, long saved, long loss, boolean heldButNotConfirmed) {
        if (!owner) {
            return "Thank you for your report. We have finished checking it. We can share the details only with the "
                    + "owner of the account. Please ask them to contact their bank.";
        }
        return switch (outcome) {
            case "RECOVERED" -> "We found your money and froze all of it: " + Words.tk(saved)
                    + ". It cannot be moved. Your bank will tell you how you get it back.";
            case "PARTIAL" -> "We froze " + Words.tk(saved) + " of the " + Words.tk(loss) + " you reported. The other "
                    + Words.tk(loss - saved) + " could not be held for good. Your bank will tell you the next steps. "
                    + "Please also report this to the police.";
            case "LOST" -> heldButNotConfirmed
                    ? "We held your money for a while, but the bank could not make it permanent without a police report "
                            + "that matches its records. Please take a police report to your bank as soon as you can."
                    : "We are sorry. The money had already been moved or taken out before it could be frozen. "
                            + "Please report this to the police and take the report to your bank.";
            case "DUPLICATE" -> "We already have a case for this payment and are working on it. You do not need to "
                    + "report it again.";
            default -> "We checked this payment in the bank records. They do not show enough to freeze anyone's money, "
                    + "so we did not. If you have more details, please take them to your bank.";
        };
    }
}

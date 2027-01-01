package com.goldenhour.rules;

import java.util.List;

/** A RULE_CHANGE of one run: the document that lost its force and the cards made from the new one. */
public record RuleChange(String withdrawn, List<Card> cards) {
}

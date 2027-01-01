package com.goldenhour.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.goldenhour.decide.Story;
import com.goldenhour.explain.Language;
import com.goldenhour.understand.MessageReading;
import com.goldenhour.understand.MessageReading.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the answers do to the story the first message told. */
class CaseReaderTest {
    private static MessageReading reading(Kind kind, boolean trick) {
        return new MessageReading(kind, Language.ENGLISH, List.of(), trick, false, List.of(), List.of(), false, false,
                false, "");
    }

    private static Story.Kind story(MessageReading first, MessageReading answer) {
        return CaseReader.story(List.of(first), List.of(answer), true).kind();
    }

    @Test
    void anAnswerThatSoundsLikeAQuarrelDoesNotUndoADescribedTrick() {
        assertEquals(Story.Kind.THEFT, story(reading(Kind.THEFT, true), reading(Kind.DISPUTE, true)));
        assertEquals(Story.Kind.DISPUTE, story(reading(Kind.THEFT, false), reading(Kind.DISPUTE, false)));
        assertEquals(Story.Kind.WRONG_NUMBER,
                story(reading(Kind.THEFT, true), reading(Kind.MISTAKEN_TRANSFER, false)));
    }
}

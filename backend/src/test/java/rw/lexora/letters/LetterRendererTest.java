package rw.lexora.letters;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class LetterRendererTest {
    @Test
    void fillsKnownPlaceholdersAndToleratesSpaces() {
        String out = LetterRenderer.render("Dear {{ client.name }}, re {{matter.reference}} on {{today}}.",
                Map.of("client.name", "Acme Ltd", "matter.reference", "MT-2026-00001", "today", "18 December 2026"));
        assertThat(out).isEqualTo("Dear Acme Ltd, re MT-2026-00001 on 18 December 2026.");
    }

    @Test
    void aMissingValueBecomesNothing() {
        assertThat(LetterRenderer.render("Case {{matter.caseNumber}}.", Map.of())).isEqualTo("Case .");
    }

    @Test
    void valuesWithSpecialCharactersAreKeptAsTyped() {
        assertThat(LetterRenderer.render("{{client.name}}", Map.of("client.name", "A$B \\ C"))).isEqualTo("A$B \\ C");
    }

    @Test
    void listsUnknownPlaceholdersOnceEach() {
        assertThat(LetterRenderer.unknown("{{client.name}} {{foo}} {{ bar.baz }} {{foo}}")).containsExactly("foo", "bar.baz");
        assertThat(LetterRenderer.unknown("plain text")).isEmpty();
        assertThat(LetterRenderer.unknown(null)).isEmpty();
    }
}

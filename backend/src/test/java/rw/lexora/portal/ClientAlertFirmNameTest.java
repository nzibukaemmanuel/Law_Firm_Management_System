package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientAlertFirmNameTest {
    @Test
    void theFirmNameLeadsTheSubjectAndSignsTheEmailInEveryLanguage() {
        for (String lang : new String[]{"en", "fr", "rw"}) {
            String[] t = ClientAlertService.Texts.of(ClientAlertService.Group.INVOICES, lang, "https://x/portal", "Kigali Law Partners");
            assertThat(t[0]).startsWith("Kigali Law Partners: ");
            assertThat(t[1]).endsWith("\n\nKigali Law Partners");
            assertThat(t[1]).doesNotContain("LEXORA");
        }
    }
}

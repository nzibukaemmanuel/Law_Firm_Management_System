package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientAlertFirmNameTest {
    @Test
    void theFirmNameLeadsTheSubjectAndSignsTheEmailInEveryLanguage() {
        for (String lang : new String[]{"en", "fr", "rw"}) {
            String[] t = ClientAlertService.Texts.of(ClientAlertService.Group.INVOICES, "INVOICE_ISSUED", lang, "https://x/portal", "Kigali Law Partners");
            assertThat(t[0]).startsWith("Kigali Law Partners: ");
            assertThat(t[1]).endsWith("\n\nKigali Law Partners");
            assertThat(t[1]).doesNotContain("LEXORA");
        }
    }

    @Test
    void paymentClaimEmailsSayWhatHappenedWithNoAmount() {
        String[] ok = ClientAlertService.Texts.of(ClientAlertService.Group.INVOICES, "PAYMENT_CLAIM_ACCEPTED", "en", "https://x/portal", "LEXORA");
        String[] no = ClientAlertService.Texts.of(ClientAlertService.Group.INVOICES, "PAYMENT_CLAIM_REJECTED", "fr", "https://x/portal", "LEXORA");
        String[] kin = ClientAlertService.Texts.of(ClientAlertService.Group.INVOICES, "PAYMENT_CLAIM_ACCEPTED", "rw", "https://x/portal", "LEXORA");
        assertThat(ok[0]).contains("confirmed your payment");
        assertThat(no[0]).contains("pas pu confirmer");
        assertThat(kin[0]).contains("cyemeje ubwishyu");
        assertThat(ok[1]).contains("https://x/portal").doesNotContain("RWF");
    }
}

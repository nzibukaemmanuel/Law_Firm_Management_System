package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import rw.lexora.common.api.ApiException;

class PasswordPolicyTest {
    @Test
    void acceptsStrongPassword() {
        assertThatCode(() -> PasswordPolicy.validate("Str0ngPassw0rd!")).doesNotThrowAnyException();
    }

    @Test
    void rejectsWeakPasswords() {
        for (String weak : new String[]{null, "", "Short1a", "alllowercase123", "ALLUPPERCASE123", "NoDigitsHereAtAll"}) {
            assertThatThrownBy(() -> PasswordPolicy.validate(weak)).isInstanceOf(ApiException.class);
        }
    }
}
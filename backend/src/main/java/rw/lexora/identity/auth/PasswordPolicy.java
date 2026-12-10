package rw.lexora.identity.auth;

import org.springframework.http.HttpStatus;
import rw.lexora.common.api.ApiException;

public final class PasswordPolicy {
    public static final int MIN_LENGTH = 12;

    private PasswordPolicy() {}

    public static void validate(String password) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > 128
                || password.chars().noneMatch(Character::isUpperCase)
                || password.chars().noneMatch(Character::isLowerCase)
                || password.chars().noneMatch(Character::isDigit)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD",
                    "Password must be 12-128 characters and include upper-case, lower-case and a digit");
        }
    }
}
package rw.lexora.identity.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import rw.lexora.identity.domain.User;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email,
                               @NotBlank @Size(max = 128) String password,
                               @Size(max = 16) String mfaCode) {}

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 254) String email) {}

    public record ResetPasswordRequest(@NotBlank @Size(max = 200) String token,
                                       @NotBlank @Size(max = 128) String newPassword) {}

    public record ChangePasswordRequest(@NotBlank @Size(max = 128) String currentPassword,
                                        @NotBlank @Size(max = 128) String newPassword) {}

    public record MfaCodeRequest(@NotBlank @Size(max = 10) String code) {}

    public record MfaSetupResponse(String secret, String otpauthUri) {}

    public record MfaEnabledResponse(List<String> recoveryCodes) {}

    public record UserSummary(UUID id, String email, String fullName, List<String> roles, List<String> permissions,
                              boolean mfaEnabled, boolean mfaRequired, boolean mfaSetupRequired) {
        /** A user who must enrol in MFA sees no permissions until they have. */
        public static UserSummary from(User u, boolean mfaRequired, boolean mfaSetupRequired) {
            return new UserSummary(u.getId(), u.getEmail(), u.getFullName(),
                    u.getRoles().stream().map(r -> r.getCode()).sorted().toList(),
                    mfaSetupRequired ? List.of() : u.permissionCodes().stream().sorted().toList(), u.isMfaEnabled(),
                    mfaRequired, mfaSetupRequired);
        }
    }

    /** {@code refreshToken} is filled in only for the mobile app, which cannot use the browser's HttpOnly cookie. */
    public record AuthResponse(String accessToken, long expiresIn, UserSummary user, String refreshToken) {
        public AuthResponse(String accessToken, long expiresIn, UserSummary user) {
            this(accessToken, expiresIn, user, null);
        }

        public AuthResponse withRefreshToken(String token) {
            return new AuthResponse(accessToken, expiresIn, user, token);
        }
    }

    public record RefreshRequest(@Size(max = 200) String refreshToken) {}

    /** Service result: the body for the client and the raw refresh token destined for an HttpOnly cookie. */
    public record LoginResult(AuthResponse body, String refreshToken) {}

    public record ClientInfo(String ip, String userAgent) {}
}
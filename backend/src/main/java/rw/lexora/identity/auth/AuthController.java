package rw.lexora.identity.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.auth.AuthDtos.*;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.identity.security.SecurityProperties;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    static final String COOKIE = "lexora_rt";
    /** Sent by the mobile app. In this mode the refresh token travels in the body and the cookie is never used. */
    static final String CLIENT_HEADER = "X-Lexora-Client";

    private final AuthService auth;
    private final SecurityProperties props;

    public AuthController(AuthService auth, SecurityProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest req, HttpServletRequest http,
                                           HttpServletResponse res) {
        return respond(auth.login(req, info(http)), res, isMobile(http));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@CookieValue(name = COOKIE, required = false) String cookieToken,
                                             @RequestBody(required = false) @Valid RefreshRequest body,
                                             HttpServletRequest http, HttpServletResponse res) {
        boolean mobile = isMobile(http);
        // One source only: a mobile request never falls back to the cookie, and a browser request ignores the body.
        String token = mobile ? (body == null ? null : body.refreshToken()) : cookieToken;
        try {
            return respond(auth.refresh(token, info(http)), res, mobile);
        } catch (RuntimeException e) {
            if (!mobile) clearCookie(res);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@CookieValue(name = COOKIE, required = false) String cookieToken,
                       @RequestBody(required = false) @Valid RefreshRequest body, HttpServletRequest http,
                       HttpServletResponse res) {
        boolean mobile = isMobile(http);
        auth.logout(mobile ? (body == null ? null : body.refreshToken()) : cookieToken);
        if (!mobile) clearCookie(res);
    }

    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll(HttpServletResponse res) {
        auth.logoutAll(CurrentUser.require().id());
        clearCookie(res);
    }

    @GetMapping("/me")
    public ApiResponse<UserSummary> me() {
        return ApiResponse.ok(auth.me(CurrentUser.require().id()));
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody ForgotPasswordRequest req) {
        auth.forgotPassword(req.email());
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetPasswordRequest req) {
        auth.resetPassword(req.token(), req.newPassword());
    }

    @PostMapping("/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void change(@Valid @RequestBody ChangePasswordRequest req, HttpServletResponse res) {
        auth.changePassword(CurrentUser.require().id(), req.currentPassword(), req.newPassword());
        clearCookie(res);
    }

    @PostMapping("/mfa/setup")
    public ApiResponse<MfaSetupResponse> mfaSetup() {
        return ApiResponse.ok(auth.setupMfa(CurrentUser.require().id()));
    }

    @PostMapping("/mfa/enable")
    public ApiResponse<MfaEnabledResponse> mfaEnable(@Valid @RequestBody MfaCodeRequest req) {
        return ApiResponse.ok(auth.enableMfa(CurrentUser.require().id(), req.code()));
    }

    private ApiResponse<AuthResponse> respond(LoginResult r, HttpServletResponse res, boolean mobile) {
        if (mobile) return ApiResponse.ok(r.body().withRefreshToken(r.refreshToken()));
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(r.refreshToken(), Duration.ofDays(props.refreshTtlDays())).toString());
        return ApiResponse.ok(r.body());
    }

    private static boolean isMobile(HttpServletRequest r) {
        return "mobile".equals(r.getHeader(CLIENT_HEADER));
    }

    private void clearCookie(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    /** HttpOnly + SameSite=Strict, scoped to the auth path so it is never sent to other endpoints. */
    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(props.cookieSecure()).sameSite("Strict")
                .path("/api/v1/auth").maxAge(maxAge).build();
    }

    private static ClientInfo info(HttpServletRequest r) {
        String ua = r.getHeader(HttpHeaders.USER_AGENT);
        return new ClientInfo(r.getRemoteAddr(), ua == null ? null : ua.substring(0, Math.min(255, ua.length())));
    }
}
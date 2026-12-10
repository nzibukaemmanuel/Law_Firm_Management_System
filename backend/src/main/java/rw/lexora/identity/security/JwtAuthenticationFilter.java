package rw.lexora.identity.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.UserRepository;

/**
 * Authenticates bearer tokens. Roles and permissions are loaded from the database on every request,
 * so role/permission changes and account disabling take effect immediately.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;

    public JwtAuthenticationFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            jwt.parseSubject(header.substring(7).trim())
                    .flatMap(users::findById)
                    .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                    .ifPresent(this::authenticate);
        }
        chain.doFilter(req, res);
    }

    private void authenticate(User u) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        u.getRoles().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r.getCode())));
        u.permissionCodes().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        var principal = new AuthenticatedUser(u.getId(), u.getEmail(), u.getFullName());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    }
}
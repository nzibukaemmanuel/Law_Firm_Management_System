package rw.lexora.identity.security;

import java.util.UUID;

/** Principal placed in the SecurityContext after a valid access token. */
public record AuthenticatedUser(UUID id, String email, String fullName) {
}
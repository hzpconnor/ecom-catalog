package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The claims of the caller's access token that a just-in-time provisioned profile is built from.
 *
 * <p>The email comes from the {@code email} claim and the display name from {@code name}, then
 * {@code preferred_username}, then the local part of the email.
 */
public record ProfileClaims(UUID userId, String email, String displayName) {

    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int MAX_DISPLAY_NAME_LENGTH = 64;

    /**
     * Reads the claims of the access token of the current request.
     */
    public static ProfileClaims current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            throw ApiException.unauthorized("No authenticated user");
        }
        String subject = token.getToken().getSubject();
        if (subject == null) {
            throw ApiException.unauthorized("No authenticated user");
        }
        UUID userId;
        try {
            userId = UUID.fromString(subject);
        } catch (IllegalArgumentException e) {
            throw ApiException.unauthorized("The subject of the access token is not a user id");
        }
        return of(userId, token.getToken().getClaimAsString("email"),
                token.getToken().getClaimAsString("name"),
                token.getToken().getClaimAsString("preferred_username"));
    }

    /**
     * Builds the claims from raw token values; a blank value counts as absent.
     */
    public static ProfileClaims of(UUID userId, String emailClaim, String nameClaim, String preferredUsernameClaim) {
        // The realm uses the email as user name, so the user name is a safe fallback for a token
        // that was issued without the email scope.
        String email = firstNonBlank(emailClaim, preferredUsernameClaim);
        if (email == null) {
            throw ApiException.unauthorized("The access token carries no email claim");
        }
        email = email.trim();
        String displayName = firstNonBlank(nameClaim, preferredUsernameClaim, localPart(email));
        return new ProfileClaims(userId, truncate(email, MAX_EMAIL_LENGTH),
                truncate(displayName.trim(), MAX_DISPLAY_NAME_LENGTH));
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String localPart(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return email;
        }
        return email.substring(0, at);
    }

    /**
     * Keeps a value inside the column length without splitting a surrogate pair.
     */
    private static String truncate(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        int end = maxLength;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }
}

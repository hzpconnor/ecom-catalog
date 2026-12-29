package com.xinxi.ecom.user.account;

/**
 * Keycloak requires both {@code firstName} and {@code lastName} in the user profile, so the display
 * name is split: everything before the first whitespace is the first name, the rest is the last
 * name. A single token becomes first name plus the fallback last name {@code User}.
 */
public record DisplayName(String firstName, String lastName) {

    static final String FALLBACK_LAST_NAME = "User";

    public static DisplayName split(String displayName) {
        String trimmed = displayName == null ? "" : displayName.trim();
        int space = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                space = i;
                break;
            }
        }
        if (space < 0) {
            return new DisplayName(trimmed, FALLBACK_LAST_NAME);
        }
        String first = trimmed.substring(0, space);
        String last = trimmed.substring(space + 1).trim();
        return new DisplayName(first, last.isEmpty() ? FALLBACK_LAST_NAME : last);
    }
}

package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the profile of a user that exists in Keycloak but has no row in the local database, for
 * example the accounts that the platform bootstrap script seeds.
 *
 * <p>The insert is idempotent under concurrent first calls: {@code on conflict do nothing} covers
 * both the primary key and the unique index on the lowercased email, and the row is read back
 * afterwards, so the loser of a race returns the profile of the winner instead of failing.
 *
 * <p>No {@code user.registered} event is published. The event catalogue reserves that event for the
 * registration flow; a just-in-time profile only repairs the read side of an account that already
 * exists, so no consumer has to react to it.
 */
@Component
public class ProfileProvisioner {

    private static final String INSERT = """
            insert into users (id, email, display_name, phone, status, created_at, updated_at)
            values (?, ?, ?, null, 'ACTIVE', now(), now())
            on conflict do nothing
            """;

    private final JdbcTemplate jdbcTemplate;
    private final UserRepository userRepository;

    public ProfileProvisioner(JdbcTemplate jdbcTemplate, UserRepository userRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.userRepository = userRepository;
    }

    /**
     * Inserts the profile if it is still missing and returns the stored row.
     *
     * @throws ApiException 409 EMAIL_ALREADY_REGISTERED when the email belongs to another profile
     */
    @Transactional
    public User provision(ProfileClaims claims) {
        jdbcTemplate.update(INSERT, claims.userId(), claims.email(), claims.displayName());
        return userRepository.findById(claims.userId())
                .orElseThrow(() -> ApiException.conflict("EMAIL_ALREADY_REGISTERED",
                        "Email " + claims.email() + " already belongs to another profile"));
    }
}

package com.xinxi.ecom.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xinxi.ecom.commons.outbox.OutboxRelay;
import com.xinxi.ecom.commons.test.AbstractInfraIT;
import com.xinxi.ecom.commons.test.JwtTestSupport;
import com.xinxi.ecom.user.account.ProfileClaims;
import com.xinxi.ecom.user.account.UserProfile;
import com.xinxi.ecom.user.account.UserService;
import com.xinxi.ecom.user.keycloak.InMemoryKeycloakAdminClient;
import com.xinxi.ecom.user.keycloak.KeycloakUser;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Whole stack against embedded PostgreSQL and Kafka: HTTP contract, persistence, the outbox and the
 * user.registered event. Keycloak is replaced by an in memory fake, so the test never leaves the JVM.
 */
@SpringBootTest(properties = "ecom.keycloak.enabled=false")
@AutoConfigureMockMvc
class UserServiceIT extends AbstractInfraIT {

    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-222222222299");
    private static final String PASSWORD = "Secret1234";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryKeycloakAdminClient keycloak;

    @Autowired
    private UserService userService;

    // ---- registration ----

    @Test
    void registrationCreatesTheKeycloakUserTheProfileAndTheEvent() throws Exception {
        String email = uniqueEmail();
        int createdBefore = keycloak.createdUserIds().size();

        MvcResult result = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email, "Ada Lovelace King", "13800000000")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.userId").isString())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Ada Lovelace King"))
                .andExpect(jsonPath("$.phone").value("13800000000"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn();
        UUID userId = userIdOf(result);

        List<UUID> created = keycloak.createdUserIds();
        assertThat(created).hasSize(createdBefore + 1);
        UUID keycloakUserId = created.get(created.size() - 1);
        assertThat(keycloakUserId).isEqualTo(userId);
        assertThat(keycloak.hasCustomerRole(keycloakUserId)).isTrue();
        assertThat(keycloak.roleAssignments()).doesNotContain(keycloakUserId);
        KeycloakUser keycloakUser = keycloak.user(keycloakUserId).orElseThrow();
        assertThat(keycloakUser.firstName()).isEqualTo("Ada");
        assertThat(keycloakUser.lastName()).isEqualTo("Lovelace King");
        assertThat(keycloakUser.username()).isEqualTo(email);

        outboxRelay.relay();
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(outboxStatus(userId)).isEqualTo("SENT"));
        assertThat(jdbcTemplate.queryForObject(
                "select topic from outbox_events where aggregate_id = ?", String.class, userId))
                .isEqualTo("ecom.user.events");
        assertThat(jdbcTemplate.queryForObject(
                "select event_type from outbox_events where aggregate_id = ?", String.class, userId))
                .isEqualTo("user.registered");
        String payload = jdbcTemplate.queryForObject(
                "select payload from outbox_events where aggregate_id = ?", String.class, userId);
        assertThat(payload).contains("user.registered").contains(email).contains("Ada Lovelace King");
    }

    @Test
    void registrationAssignsTheCustomerRoleWhenItIsNotARealmDefault() throws Exception {
        keycloak.setCustomerRoleIsDefault(false);
        try {
            UUID userId = register(uniqueEmail(), "Role Owner");

            List<UUID> created = keycloak.createdUserIds();
            UUID keycloakUserId = created.get(created.size() - 1);
            assertThat(keycloakUserId).isEqualTo(userId);
            assertThat(keycloak.roleAssignments()).contains(keycloakUserId);
            assertThat(keycloak.hasCustomerRole(keycloakUserId)).isTrue();
        } finally {
            keycloak.setCustomerRoleIsDefault(true);
        }
    }

    @Test
    void registrationRejectsAnInvalidBody() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\",\"displayName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void registrationRejectsAnEmailThatIsAlreadyRegistered() throws Exception {
        String email = uniqueEmail();
        register(email, "First Owner");
        int createdBefore = keycloak.createdUserIds().size();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email.toUpperCase(java.util.Locale.ROOT), "Second Owner", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"))
                .andExpect(jsonPath("$.status").value(409));

        assertThat(keycloak.createdUserIds()).hasSize(createdBefore);
    }

    @Test
    void registrationReportsAnUnreachableKeycloak() throws Exception {
        String email = uniqueEmail();
        keycloak.setUnavailable(true);
        try {
            mockMvc.perform(post("/api/v1/users")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(registerBody(email, "No Keycloak", null)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("KEYCLOAK_UNAVAILABLE"))
                    .andExpect(jsonPath("$.status").value(503));
        } finally {
            keycloak.setUnavailable(false);
        }

        assertThat(countUsers(email)).isZero();
    }

    @Test
    void registrationDeletesTheKeycloakUserWhenTheLocalRowCannotBeCreated() throws Exception {
        String email = uniqueEmail();
        keycloak.setCreateHook(user -> jdbcTemplate.update("""
                insert into users (id, email, display_name, status, created_at, updated_at)
                values (?, ?, ?, 'ACTIVE', now(), now())
                """, UUID.randomUUID(), user.email(), "Concurrent Winner"));
        try {
            mockMvc.perform(post("/api/v1/users")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(registerBody(email, "Late Comer", null)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        } finally {
            keycloak.setCreateHook(null);
        }

        List<UUID> created = keycloak.createdUserIds();
        UUID keycloakUserId = created.get(created.size() - 1);
        assertThat(keycloak.deletedUserIds()).contains(keycloakUserId);
        assertThat(keycloak.user(keycloakUserId)).isEmpty();
        assertThat(countUsers(email)).isEqualTo(1);
    }

    // ---- profile ----

    @Test
    void profileRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void profileIsReadableAndUpdatable() throws Exception {
        UUID userId = register(uniqueEmail(), "Profile Owner");

        mockMvc.perform(get("/api/v1/users/me").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.displayName").value("Profile Owner"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(put("/api/v1/users/me")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Renamed Owner\",\"phone\":\"13900000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Renamed Owner"))
                .andExpect(jsonPath("$.phone").value("13900000000"));

        mockMvc.perform(get("/api/v1/users/me").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Renamed Owner"));
    }

    @Test
    void profileIsProvisionedFromTheTokenClaimsOnTheFirstCall() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = uniqueEmail();

        mockMvc.perform(get("/api/v1/users/me").with(token(userId, email, "Alice Example", "alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Alice Example"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").isString());

        assertThat(countUsersById(userId)).isEqualTo(1);
        // a just-in-time profile repairs the read side of an existing account and publishes no event
        assertThat(outboxCount(userId)).isZero();
    }

    @Test
    void aSecondCallDoesNotCreateADuplicateProfile() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = uniqueEmail();

        mockMvc.perform(get("/api/v1/users/me").with(token(userId, email, "Alice Example", "alice")))
                .andExpect(status().isOk());
        String createdAt = read(mockMvc.perform(get("/api/v1/users/me")
                        .with(token(userId, email, "Alice Example", "alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Alice Example"))
                .andReturn(), "createdAt");

        assertThat(countUsersById(userId)).isEqualTo(1);
        assertThat(countUsers(email)).isEqualTo(1);
        assertThat(createdAt).isNotBlank();
    }

    @Test
    void aTokenWithoutANameClaimFallsBackToTheEmailLocalPart() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = uniqueEmail();

        mockMvc.perform(get("/api/v1/users/me").with(token(userId, email, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value(email.substring(0, email.indexOf('@'))));
    }

    @Test
    void profileUpdateProvisionsAMissingProfile() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = uniqueEmail();

        mockMvc.perform(put("/api/v1/users/me")
                        .with(token(userId, email, "Alice Example", "alice"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Renamed Just In Time\",\"phone\":\"13700000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Renamed Just In Time"))
                .andExpect(jsonPath("$.phone").value("13700000000"));

        assertThat(countUsersById(userId)).isEqualTo(1);
        assertThat(outboxCount(userId)).isZero();
    }

    @Test
    void concurrentFirstCallsCreateExactlyOneProfile() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = uniqueEmail();
        ProfileClaims claims = ProfileClaims.of(userId, email, "Concurrent User", null);
        int callers = 8;

        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<UserProfile>> results = new ArrayList<>();
            for (int index = 0; index < callers; index++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return userService.getMyProfile(claims);
                }));
            }
            start.countDown();
            for (Future<UserProfile> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS).userId()).isEqualTo(userId);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(countUsersById(userId)).isEqualTo(1);
        assertThat(outboxCount(userId)).isZero();
    }

    @Test
    void internalEndpointsDoNotProvisionAProfile() throws Exception {
        UUID userId = UUID.randomUUID();

        mockMvc.perform(get("/internal/v1/users/{userId}", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));

        assertThat(countUsersById(userId)).isZero();
    }

    @Test
    void profileUpdateRejectsABlankDisplayName() throws Exception {
        UUID userId = register(uniqueEmail(), "Validation Owner");

        mockMvc.perform(put("/api/v1/users/me")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("displayName"));
    }

    // ---- addresses ----

    @Test
    void addressesCanBeCreatedListedUpdatedAndDeleted() throws Exception {
        UUID userId = register(uniqueEmail(), "Address Owner");

        MvcResult created = mockMvc.perform(post("/api/v1/users/me/addresses")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody("Ada Lovelace", false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.recipientName").value("Ada Lovelace"))
                .andExpect(jsonPath("$.postalCode").value("100000"))
                .andExpect(jsonPath("$.isDefault").value(false))
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn();
        UUID addressId = UUID.fromString(read(created, "id"));

        mockMvc.perform(get("/api/v1/users/me/addresses").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(addressId.toString()));

        mockMvc.perform(put("/api/v1/users/me/addresses/{addressId}", addressId)
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody("Ada Byron", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientName").value("Ada Byron"))
                .andExpect(jsonPath("$.isDefault").value(true));

        mockMvc.perform(delete("/api/v1/users/me/addresses/{addressId}", addressId)
                        .with(JwtTestSupport.customer(userId)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/addresses").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void addressCreationRejectsAMissingField() throws Exception {
        UUID userId = register(uniqueEmail(), "Address Validation");

        mockMvc.perform(post("/api/v1/users/me/addresses")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientName\":\"Ada\",\"phone\":\"13800000000\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void settingTheDefaultAddressClearsThePreviousOne() throws Exception {
        UUID userId = register(uniqueEmail(), "Default Owner");
        UUID first = createAddress(userId, "First Recipient", true);
        UUID second = createAddress(userId, "Second Recipient", false);

        mockMvc.perform(post("/api/v1/users/me/addresses/{addressId}/default", second)
                        .with(JwtTestSupport.customer(userId)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/addresses").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second.toString()))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[1].id").value(first.toString()))
                .andExpect(jsonPath("$[1].isDefault").value(false));
        assertThat(isDefault(first)).isFalse();
    }

    @Test
    void anAddressOfAnotherUserIsNotFound() throws Exception {
        UUID owner = register(uniqueEmail(), "Owner");
        UUID intruder = register(uniqueEmail(), "Intruder");
        UUID addressId = createAddress(owner, "Private Recipient", false);

        mockMvc.perform(put("/api/v1/users/me/addresses/{addressId}", addressId)
                        .with(JwtTestSupport.customer(intruder))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody("Stolen", false)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));

        mockMvc.perform(delete("/api/v1/users/me/addresses/{addressId}", addressId)
                        .with(JwtTestSupport.customer(intruder)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/users/me/addresses/{addressId}/default", addressId)
                        .with(JwtTestSupport.customer(intruder)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));

        mockMvc.perform(put("/api/v1/users/me/addresses/{addressId}", UUID.randomUUID())
                        .with(JwtTestSupport.customer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody("Missing", false)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));
    }

    @Test
    void aMalformedAddressIdIsAValidationError() throws Exception {
        UUID userId = register(uniqueEmail(), "Malformed Owner");

        mockMvc.perform(delete("/api/v1/users/me/addresses/not-a-uuid").with(JwtTestSupport.customer(userId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---- admin ----

    @Test
    void adminListRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void adminListForbidsACustomer() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").with(JwtTestSupport.customer(UUID.randomUUID())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void adminListReturnsThePageEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.totalPages").isNumber());
    }

    @Test
    void adminListFindsAUserByEmailOrDisplayName() throws Exception {
        String email = uniqueEmail();
        UUID userId = register(email, "Searchable " + UUID.randomUUID());

        mockMvc.perform(get("/api/v1/admin/users").param("q", email).with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].userId").value(userId.toString()))
                .andExpect(jsonPath("$.items[0].email").value(email));

        mockMvc.perform(get("/api/v1/admin/users").param("q", email).param("sort", "email,asc")
                        .with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].userId").value(userId.toString()));
    }

    @Test
    void adminListRejectsAnUnknownSortField() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users?sort=secret,asc").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void adminListRejectsAnOversizedPage() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users?size=101").with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void adminReadsAndDisablesAUser() throws Exception {
        UUID userId = register(uniqueEmail(), "Status Owner");

        mockMvc.perform(get("/api/v1/admin/users/{userId}", userId).with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(patch("/api/v1/admin/users/{userId}/status", userId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));

        mockMvc.perform(get("/api/v1/admin/users/{userId}", userId).with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));
    }

    @Test
    void adminStatusRejectsAnUnknownValue() throws Exception {
        UUID userId = register(uniqueEmail(), "Status Validation");

        mockMvc.perform(patch("/api/v1/admin/users/{userId}/status", userId)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BANANA\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void adminEndpointsReportAnUnknownUser() throws Exception {
        UUID unknown = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/admin/users/{userId}", unknown).with(JwtTestSupport.admin(ADMIN_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));

        mockMvc.perform(patch("/api/v1/admin/users/{userId}/status", unknown)
                        .with(JwtTestSupport.admin(ADMIN_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    // ---- internal ----

    @Test
    void internalUserNeedsNoToken() throws Exception {
        String email = uniqueEmail();
        UUID userId = register(email, "Internal Owner");

        mockMvc.perform(get("/internal/v1/users/{userId}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Internal Owner"));
    }

    @Test
    void internalUserOfAnUnknownIdIsNotFound() throws Exception {
        mockMvc.perform(get("/internal/v1/users/{userId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    @Test
    void internalAddressIsReadableWithoutAToken() throws Exception {
        UUID userId = register(uniqueEmail(), "Internal Address Owner");
        UUID addressId = createAddress(userId, "Internal Recipient", true);

        mockMvc.perform(get("/internal/v1/users/{userId}/addresses/{addressId}", userId, addressId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(addressId.toString()))
                .andExpect(jsonPath("$.recipientName").value("Internal Recipient"))
                .andExpect(jsonPath("$.isDefault").value(true));

        mockMvc.perform(get("/internal/v1/users/{userId}/addresses/{addressId}", userId, UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));
    }

    @Test
    void internalBatchOmitsUnknownUsers() throws Exception {
        UUID first = register(uniqueEmail(), "Batch First");
        UUID second = register(uniqueEmail(), "Batch Second");

        String body = "{\"userIds\":[\"" + first + "\",\"" + UUID.randomUUID() + "\",\"" + second + "\"]}";
        mockMvc.perform(post("/internal/v1/users:batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].userId").value(first.toString()))
                .andExpect(jsonPath("$[1].userId").value(second.toString()));
    }

    @Test
    void internalBatchRejectsMoreThanOneHundredIds() throws Exception {
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < 101; i++) {
            if (i > 0) {
                ids.append(',');
            }
            ids.append('"').append(UUID.randomUUID()).append('"');
        }

        mockMvc.perform(post("/internal/v1/users:batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userIds\":[" + ids + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("userIds"));
    }

    // ---- persistence ----

    @Test
    void flywayCreatesTheSchemaAndTheIndexes() {
        Integer tables = jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('users', 'addresses', 'outbox_events', 'processed_events')
                """, Integer.class);
        assertThat(tables).isEqualTo(4);

        Integer emailIndex = jdbcTemplate.queryForObject("""
                select count(*) from pg_indexes
                where tablename = 'users' and indexname = 'ux_users_email'
                """, Integer.class);
        assertThat(emailIndex).isEqualTo(1);

        Integer addressIndex = jdbcTemplate.queryForObject("""
                select count(*) from pg_indexes
                where tablename = 'addresses' and indexname = 'idx_addresses_user'
                """, Integer.class);
        assertThat(addressIndex).isEqualTo(1);
    }

    // ---- helpers ----

    private String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private static String registerBody(String email, String displayName, String phone) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"displayName\":\"" + displayName
                + "\"" + (phone == null ? "" : ",\"phone\":\"" + phone + "\"") + "}";
    }

    private static String addressBody(String recipientName, boolean isDefault) {
        return "{\"recipientName\":\"" + recipientName + "\",\"phone\":\"13800000000\",\"province\":\"Beijing\","
                + "\"city\":\"Beijing\",\"district\":\"Haidian\",\"detail\":\"No. 1 Road\",\"postalCode\":\"100000\","
                + "\"isDefault\":" + isDefault + "}";
    }

    private UUID register(String email, String displayName) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email, displayName, null)))
                .andExpect(status().isCreated())
                .andReturn();
        return userIdOf(result);
    }

    private UUID createAddress(UUID userId, String recipientName, boolean isDefault) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/users/me/addresses")
                        .with(JwtTestSupport.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressBody(recipientName, isDefault)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(read(result, "id"));
    }

    private UUID userIdOf(MvcResult result) throws Exception {
        return UUID.fromString(read(result, "userId"));
    }

    private String read(MvcResult result, String field) throws Exception {
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.path(field).asString();
    }

    private boolean isDefault(UUID addressId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select is_default from addresses where id = ?", Boolean.class, addressId));
    }

    /**
     * Access token with the claims a just-in-time profile is built from.
     */
    private static RequestPostProcessor token(UUID userId, String email, String name, String preferredUsername) {
        return jwt().jwt(builder -> {
            builder.subject(userId.toString());
            builder.claim("realm_access", Map.of("roles", List.of("customer")));
            if (email != null) {
                builder.claim("email", email);
            }
            if (name != null) {
                builder.claim("name", name);
            }
            if (preferredUsername != null) {
                builder.claim("preferred_username", preferredUsername);
            }
        }).authorities(new SimpleGrantedAuthority("ROLE_customer"));
    }

    private int countUsersById(UUID userId) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from users where id = ?", Integer.class, userId);
        return count == null ? 0 : count;
    }

    private int outboxCount(UUID aggregateId) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from outbox_events where aggregate_id = ?",
                Integer.class, aggregateId);
        return count == null ? 0 : count;
    }

    private int countUsers(String email) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from users where lower(email) = lower(?)", Integer.class, email);
        return count == null ? 0 : count;
    }

    private String outboxStatus(UUID aggregateId) {
        return jdbcTemplate.queryForObject("select status from outbox_events where aggregate_id = ?",
                String.class, aggregateId);
    }

    @TestConfiguration
    static class FakeKeycloakConfiguration {

        @Bean
        InMemoryKeycloakAdminClient keycloakAdminClient() {
            return new InMemoryKeycloakAdminClient();
        }
    }
}

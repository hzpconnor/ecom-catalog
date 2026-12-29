package com.xinxi.ecom.user.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private ProfileProvisioner profileProvisioner;

    @InjectMocks
    private UserService userService;

    @Test
    void createRegisteredUserWritesTheProfileAndTheEvent() {
        UUID userId = UUID.randomUUID();
        given(userRepository.saveAndFlush(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        UserProfile result = userService.createRegisteredUser(userId, "ada@example.com", "Ada", "  ");

        assertThat(result.userId()).isEqualTo(userId);
        assertThat(result.email()).isEqualTo("ada@example.com");
        assertThat(result.displayName()).isEqualTo("Ada");
        assertThat(result.phone()).isNull();
        assertThat(result.status()).isEqualTo(UserStatus.ACTIVE);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        then(outboxService).should().enqueue(eq(Topics.USER), eq(EventTypes.USER_REGISTERED), eq(userId),
                payload.capture());
        Events.UserRegistered event = (Events.UserRegistered) payload.getValue();
        assertThat(event.userId()).isEqualTo(userId);
        assertThat(event.email()).isEqualTo("ada@example.com");
        assertThat(event.displayName()).isEqualTo("Ada");
        assertThat(event.registeredAt()).isNotNull();
    }

    @Test
    void getUserFailsForAnUnknownUser() {
        UUID userId = UUID.randomUUID();
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUser(userId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("USER_NOT_FOUND"));
    }

    @Test
    void getMyProfileProvisionsAMissingRowFromTheClaims() {
        UUID userId = UUID.randomUUID();
        ProfileClaims claims = new ProfileClaims(userId, "ada@example.com", "Ada");
        given(userRepository.findById(userId)).willReturn(Optional.empty());
        given(profileProvisioner.provision(claims)).willReturn(user(userId, "ada@example.com", "Ada"));

        UserProfile result = userService.getMyProfile(claims);

        assertThat(result.userId()).isEqualTo(userId);
        assertThat(result.email()).isEqualTo("ada@example.com");
        assertThat(result.displayName()).isEqualTo("Ada");
        then(profileProvisioner).should().provision(claims);
        // a just-in-time profile publishes no user.registered event
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void getMyProfileKeepsAnExistingProfile() {
        UUID userId = UUID.randomUUID();
        given(userRepository.findById(userId))
                .willReturn(Optional.of(user(userId, "ada@example.com", "Stored Name")));

        UserProfile result = userService.getMyProfile(new ProfileClaims(userId, "ada@example.com", "Token Name"));

        assertThat(result.displayName()).isEqualTo("Stored Name");
        then(profileProvisioner).shouldHaveNoInteractions();
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void updateMyProfileChangesTheDisplayNameAndThePhone() {
        UUID userId = UUID.randomUUID();
        ProfileClaims claims = new ProfileClaims(userId, "ada@example.com", "Ada");
        given(userRepository.findById(userId)).willReturn(Optional.of(user(userId, "ada@example.com", "Ada")));
        given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        UserProfile result = userService.updateMyProfile(claims,
                new UpdateProfileRequest(" Ada Byron ", "13800000000"));

        assertThat(result.displayName()).isEqualTo("Ada Byron");
        assertThat(result.phone()).isEqualTo("13800000000");
        then(profileProvisioner).shouldHaveNoInteractions();
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void updateMyProfileProvisionsAMissingRowFirst() {
        UUID userId = UUID.randomUUID();
        ProfileClaims claims = new ProfileClaims(userId, "ada@example.com", "Ada");
        given(userRepository.findById(userId)).willReturn(Optional.empty());
        given(profileProvisioner.provision(claims)).willReturn(user(userId, "ada@example.com", "Ada"));
        given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

        UserProfile result = userService.updateMyProfile(claims, new UpdateProfileRequest("Ada Byron", null));

        assertThat(result.displayName()).isEqualTo("Ada Byron");
        then(profileProvisioner).should().provision(claims);
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void listUsersSearchesWhenAQueryIsGiven() {
        UUID userId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        given(userRepository.search(eq("ada"), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(user(userId, "ada@example.com", "Ada")), pageable, 1));

        var page = userService.listUsers(" ada ", pageable);

        assertThat(page.items()).extracting(UserSummary::userId).containsExactly(userId);
        assertThat(page.totalElements()).isEqualTo(1);
        then(userRepository).should().search(eq("ada"), any(Pageable.class));
        then(userRepository).shouldHaveNoMoreInteractions();
    }

    @Test
    void listUsersListsEverythingWithoutAQuery() {
        Pageable pageable = PageRequest.of(0, 20);
        given(userRepository.findAll(pageable)).willReturn(new PageImpl<>(List.of(), pageable, 0));

        assertThat(userService.listUsers("  ", pageable).items()).isEmpty();
        then(userRepository).should().findAll(pageable);
        then(userRepository).shouldHaveNoMoreInteractions();
    }

    @Test
    void getInternalUsersOmitsUnknownUsersAndKeepsTheRequestOrder() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        willAnswer(invocation -> List.of(user(second, "b@example.com", "B"), user(first, "a@example.com", "A")))
                .given(userRepository).findAllById(any());

        List<InternalUser> users = userService.getInternalUsers(List.of(first, unknown, second, first));

        assertThat(users).extracting(InternalUser::userId).containsExactly(first, second);
    }

    @Test
    void updateStatusFailsForAnUnknownUser() {
        UUID userId = UUID.randomUUID();
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateStatus(userId, UserStatus.DISABLED))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("USER_NOT_FOUND"));
        then(userRepository).should().findById(userId);
        then(userRepository).shouldHaveNoMoreInteractions();
    }

    @Test
    void normalizePhoneTurnsBlankIntoNull() {
        assertThat(UserService.normalizePhone("   ")).isNull();
        assertThat(UserService.normalizePhone(null)).isNull();
        assertThat(UserService.normalizePhone(" 138 ")).isEqualTo("138");
    }

    private static User user(UUID id, String email, String displayName) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        user.setDisplayName(displayName);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        return user;
    }
}

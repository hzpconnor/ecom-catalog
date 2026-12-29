package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Local profiles. Registration writes the profile row and the outbox row for
 * {@code user.registered} in one transaction; profile updates and status changes publish no event,
 * because the event catalogue only lists user.registered.
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final OutboxService outboxService;

    public UserService(UserRepository userRepository, OutboxService outboxService) {
        this.userRepository = userRepository;
        this.outboxService = outboxService;
    }

    /**
     * Inserts the profile of a freshly created Keycloak user and enqueues {@code user.registered}.
     * A unique constraint violation means that another registration won the race.
     */
    @Transactional
    public UserProfile createRegisteredUser(UUID userId, String email, String displayName, String phone) {
        Instant now = Instant.now();
        User user = new User();
        user.setId(userId);
        user.setEmail(email);
        user.setDisplayName(displayName);
        user.setPhone(normalizePhone(phone));
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        User saved = userRepository.saveAndFlush(user);

        outboxService.enqueue(Topics.USER, EventTypes.USER_REGISTERED, userId,
                new Events.UserRegistered(userId, email, displayName, now));
        return UserProfile.from(saved);
    }

    @Transactional(readOnly = true)
    public UserProfile getProfile(UUID userId) {
        return UserProfile.from(findUser(userId));
    }

    @Transactional
    public UserProfile updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = findUser(userId);
        user.setDisplayName(request.displayName().trim());
        user.setPhone(normalizePhone(request.phone()));
        user.setUpdatedAt(Instant.now());
        return UserProfile.from(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public PageResponse<UserSummary> listUsers(String q, Pageable pageable) {
        Page<User> page = (q == null || q.isBlank())
                ? userRepository.findAll(pageable)
                : userRepository.search(q.trim(), pageable);
        return PageResponse.of(page.getContent().stream().map(UserSummary::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public UserProfile getUser(UUID userId) {
        return UserProfile.from(findUser(userId));
    }

    @Transactional
    public UserProfile updateStatus(UUID userId, UserStatus status) {
        User user = findUser(userId);
        user.setStatus(status);
        user.setUpdatedAt(Instant.now());
        return UserProfile.from(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public InternalUser getInternalUser(UUID userId) {
        return InternalUser.from(findUser(userId));
    }

    /**
     * Contact details of the users that exist; unknown users are omitted and duplicates collapse.
     */
    @Transactional(readOnly = true)
    public List<InternalUser> getInternalUsers(List<UUID> userIds) {
        Map<UUID, User> byId = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return userIds.stream()
                .distinct()
                .map(byId::get)
                .filter(Objects::nonNull)
                .map(InternalUser::from)
                .toList();
    }

    static String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private User findUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User " + userId + " does not exist"));
    }
}

package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.user.Uuids;
import jakarta.validation.Valid;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administration of customer profiles; the security configuration requires ROLE_admin for
 * /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private static final Set<String> SORT_FIELDS = Set.of("email", "displayName", "status", "createdAt");

    private final UserService userService;

    public AdminUserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public PageResponse<UserSummary> listUsers(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q) {
        return userService.listUsers(q, PageRequests.of(page, size, sort, SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/{userId}")
    public UserProfile getUser(@PathVariable String userId) {
        return userService.getUser(Uuids.parse(userId, "userId"));
    }

    @PatchMapping("/{userId}/status")
    public UserProfile updateUserStatus(@PathVariable String userId, @Valid @RequestBody UpdateStatusRequest request) {
        return userService.updateStatus(Uuids.parse(userId, "userId"), UserStatus.valueOf(request.status()));
    }
}

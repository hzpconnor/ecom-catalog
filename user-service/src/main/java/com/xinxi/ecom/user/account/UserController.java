package com.xinxi.ecom.user.account;

import com.xinxi.ecom.commons.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registration (anonymous) and the profile of the authenticated user.
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final RegistrationService registrationService;
    private final UserService userService;

    public UserController(RegistrationService registrationService, UserService userService) {
        this.registrationService = registrationService;
        this.userService = userService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserProfile register(@Valid @RequestBody RegisterRequest request) {
        return registrationService.register(request);
    }

    @GetMapping("/me")
    public UserProfile getMyProfile() {
        return userService.getProfile(CurrentUser.requiredUserId());
    }

    @PutMapping("/me")
    public UserProfile updateMyProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateProfile(CurrentUser.requiredUserId(), request);
    }
}

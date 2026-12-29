package com.xinxi.ecom.user.account;

import com.xinxi.ecom.user.Uuids;
import com.xinxi.ecom.user.address.AddressDto;
import com.xinxi.ecom.user.address.AddressService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service to service endpoints; unauthenticated and only reachable inside the cluster.
 */
@RestController
@RequestMapping("/internal/v1")
public class InternalUserController {

    private final UserService userService;
    private final AddressService addressService;

    public InternalUserController(UserService userService, AddressService addressService) {
        this.userService = userService;
        this.addressService = addressService;
    }

    @GetMapping("/users/{userId}")
    public InternalUser getInternalUser(@PathVariable String userId) {
        return userService.getInternalUser(Uuids.parse(userId, "userId"));
    }

    @GetMapping("/users/{userId}/addresses/{addressId}")
    public AddressDto getInternalAddress(@PathVariable String userId, @PathVariable String addressId) {
        return addressService.getForUser(Uuids.parse(userId, "userId"), Uuids.parse(addressId, "addressId"));
    }

    @PostMapping("/users:batch")
    public List<InternalUser> getInternalUsers(@Valid @RequestBody UserIdsRequest request) {
        return userService.getInternalUsers(request.userIds());
    }
}

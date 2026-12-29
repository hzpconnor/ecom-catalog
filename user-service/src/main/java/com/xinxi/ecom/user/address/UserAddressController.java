package com.xinxi.ecom.user.address;

import com.xinxi.ecom.commons.security.CurrentUser;
import com.xinxi.ecom.user.Uuids;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Addresses of the authenticated user.
 */
@RestController
@RequestMapping("/api/v1/users/me/addresses")
public class UserAddressController {

    private final AddressService addressService;

    public UserAddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    @GetMapping
    public List<AddressDto> listMyAddresses() {
        return addressService.listMine(CurrentUser.requiredUserId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AddressDto createAddress(@Valid @RequestBody AddressRequest request) {
        return addressService.create(CurrentUser.requiredUserId(), request);
    }

    @PutMapping("/{addressId}")
    public AddressDto updateAddress(@PathVariable String addressId, @Valid @RequestBody AddressRequest request) {
        return addressService.update(CurrentUser.requiredUserId(), Uuids.parse(addressId, "addressId"), request);
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAddress(@PathVariable String addressId) {
        addressService.delete(CurrentUser.requiredUserId(), Uuids.parse(addressId, "addressId"));
    }

    @PostMapping("/{addressId}/default")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setDefaultAddress(@PathVariable String addressId) {
        addressService.setDefault(CurrentUser.requiredUserId(), Uuids.parse(addressId, "addressId"));
    }
}

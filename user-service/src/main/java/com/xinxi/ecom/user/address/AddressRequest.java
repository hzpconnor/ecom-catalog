package com.xinxi.ecom.user.address;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of the address endpoints, see api/user-service.yaml AddressRequest: the shared Address of
 * common.yaml plus isDefault, which defaults to false.
 *
 * <p>isDefault is a wrapper on purpose: the field is optional in the contract and Jackson 3 rejects
 * an absent primitive component, so an omitted flag has to be representable as null.
 */
public record AddressRequest(
        @NotBlank @Size(max = 64) String recipientName,
        @NotBlank @Size(max = 32) String phone,
        @NotBlank @Size(max = 64) String province,
        @NotBlank @Size(max = 64) String city,
        @NotBlank @Size(max = 64) String district,
        @NotBlank @Size(max = 255) String detail,
        @Size(max = 16) String postalCode,
        Boolean isDefault) {

    /**
     * True when the caller asked for the default address; an absent flag means false.
     */
    public boolean defaultRequested() {
        return Boolean.TRUE.equals(isDefault);
    }
}

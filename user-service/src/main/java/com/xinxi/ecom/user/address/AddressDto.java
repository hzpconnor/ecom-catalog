package com.xinxi.ecom.user.address;

import java.time.Instant;
import java.util.UUID;

/**
 * Address of a customer, see api/user-service.yaml AddressDto.
 */
public record AddressDto(
        UUID id,
        String recipientName,
        String phone,
        String province,
        String city,
        String district,
        String detail,
        String postalCode,
        boolean isDefault,
        Instant createdAt) {

    public static AddressDto from(Address address) {
        return new AddressDto(address.getId(), address.getRecipientName(), address.getPhone(),
                address.getProvince(), address.getCity(), address.getDistrict(), address.getDetail(),
                address.getPostalCode(), address.isDefault(), address.getCreatedAt());
    }
}

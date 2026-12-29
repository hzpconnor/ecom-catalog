package com.xinxi.ecom.user.address;

import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Addresses of a customer. An address that does not exist or belongs to another user is reported
 * as ADDRESS_NOT_FOUND, so the identifier of another user cannot be probed.
 */
@Service
public class AddressService {

    private final AddressRepository addressRepository;

    public AddressService(AddressRepository addressRepository) {
        this.addressRepository = addressRepository;
    }

    @Transactional(readOnly = true)
    public List<AddressDto> listMine(UUID userId) {
        return addressRepository.findAllForUser(userId).stream().map(AddressDto::from).toList();
    }

    @Transactional
    public AddressDto create(UUID userId, AddressRequest request) {
        Instant now = Instant.now();
        if (request.defaultRequested()) {
            clearDefault(userId, now);
        }
        Address address = new Address();
        address.setUserId(userId);
        apply(address, request);
        address.setDefault(request.defaultRequested());
        address.setCreatedAt(now);
        address.setUpdatedAt(now);
        return AddressDto.from(addressRepository.save(address));
    }

    /**
     * Replaces the address, including the default flag, because the contract defines the body as
     * the complete AddressRequest.
     */
    @Transactional
    public AddressDto update(UUID userId, UUID addressId, AddressRequest request) {
        Address address = findOwned(userId, addressId);
        Instant now = Instant.now();
        if (request.defaultRequested()) {
            clearDefault(userId, now);
        }
        apply(address, request);
        address.setDefault(request.defaultRequested());
        address.setUpdatedAt(now);
        return AddressDto.from(addressRepository.save(address));
    }

    @Transactional
    public void delete(UUID userId, UUID addressId) {
        addressRepository.delete(findOwned(userId, addressId));
    }

    @Transactional
    public void setDefault(UUID userId, UUID addressId) {
        Address address = findOwned(userId, addressId);
        Instant now = Instant.now();
        clearDefault(userId, now);
        address.setDefault(true);
        address.setUpdatedAt(now);
        addressRepository.save(address);
    }

    @Transactional(readOnly = true)
    public AddressDto getForUser(UUID userId, UUID addressId) {
        return AddressDto.from(findOwned(userId, addressId));
    }

    private Address findOwned(UUID userId, UUID addressId) {
        return addressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> ApiException.notFound("ADDRESS_NOT_FOUND",
                        "Address " + addressId + " does not exist for user " + userId));
    }

    private void clearDefault(UUID userId, Instant now) {
        for (Address other : addressRepository.findAllForUser(userId)) {
            if (other.isDefault()) {
                other.setDefault(false);
                other.setUpdatedAt(now);
            }
        }
    }

    private static void apply(Address address, AddressRequest request) {
        address.setRecipientName(request.recipientName());
        address.setPhone(request.phone());
        address.setProvince(request.province());
        address.setCity(request.city());
        address.setDistrict(request.district());
        address.setDetail(request.detail());
        address.setPostalCode(request.postalCode() == null || request.postalCode().isBlank()
                ? null
                : request.postalCode());
    }
}

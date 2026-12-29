package com.xinxi.ecom.user.address;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    private static final UUID USER_ID = UUID.fromString("22222222-2222-4222-8222-222222222201");
    private static final UUID OTHER_USER_ID = UUID.fromString("22222222-2222-4222-8222-222222222202");

    @Mock
    private AddressRepository addressRepository;

    @InjectMocks
    private AddressService addressService;

    @Test
    void anAddressOfAnotherUserIsNotFound() {
        UUID addressId = UUID.randomUUID();
        given(addressRepository.findByIdAndUserId(addressId, OTHER_USER_ID)).willReturn(Optional.empty());

        assertThatThrownBy(() -> addressService.getForUser(OTHER_USER_ID, addressId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("ADDRESS_NOT_FOUND"));
    }

    @Test
    void setDefaultClearsThePreviousDefault() {
        UUID addressId = UUID.randomUUID();
        Address previous = address(UUID.randomUUID(), true);
        Address target = address(addressId, false);
        given(addressRepository.findByIdAndUserId(addressId, USER_ID)).willReturn(Optional.of(target));
        given(addressRepository.findAllForUser(USER_ID)).willReturn(List.of(previous, target));
        given(addressRepository.save(any(Address.class))).willAnswer(invocation -> invocation.getArgument(0));

        addressService.setDefault(USER_ID, addressId);

        assertThat(previous.isDefault()).isFalse();
        assertThat(target.isDefault()).isTrue();
        then(addressRepository).should().save(target);
    }

    @Test
    void createKeepsTheFlagOfTheRequest() {
        given(addressRepository.save(any(Address.class))).willAnswer(invocation -> invocation.getArgument(0));

        AddressDto created = addressService.create(USER_ID, request(false));

        assertThat(created.isDefault()).isFalse();
        assertThat(created.recipientName()).isEqualTo("Ada Lovelace");
        assertThat(created.postalCode()).isEqualTo("100000");
    }

    @Test
    void listReturnsTheAddressesOfTheUser() {
        given(addressRepository.findAllForUser(USER_ID)).willReturn(List.of(address(UUID.randomUUID(), true)));

        assertThat(addressService.listMine(USER_ID)).hasSize(1);
        then(addressRepository).should().findAllForUser(USER_ID);
        then(addressRepository).shouldHaveNoMoreInteractions();
    }

    private static AddressRequest request(boolean isDefault) {
        return new AddressRequest("Ada Lovelace", "13800000000", "Beijing", "Beijing", "Haidian", "No. 1 Road",
                "100000", isDefault);
    }

    private static Address address(UUID id, boolean isDefault) {
        Address address = new Address();
        address.setId(id);
        address.setUserId(USER_ID);
        address.setRecipientName("Ada Lovelace");
        address.setPhone("13800000000");
        address.setProvince("Beijing");
        address.setCity("Beijing");
        address.setDistrict("Haidian");
        address.setDetail("No. 1 Road");
        address.setPostalCode("100000");
        address.setDefault(isDefault);
        address.setCreatedAt(Instant.now());
        address.setUpdatedAt(Instant.now());
        return address;
    }
}

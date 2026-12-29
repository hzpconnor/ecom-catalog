package com.xinxi.ecom.user.address;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AddressRepository extends JpaRepository<Address, UUID> {

    /**
     * Addresses of one user, the default address first.
     */
    @Query("""
            select a from Address a
            where a.userId = :userId
            order by a.isDefault desc, a.createdAt asc
            """)
    List<Address> findAllForUser(@Param("userId") UUID userId);

    Optional<Address> findByIdAndUserId(UUID id, UUID userId);
}

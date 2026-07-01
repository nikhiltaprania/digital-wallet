package com.digitalwallet.orchestration.repository;

import com.digitalwallet.orchestration.domain.Merchant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerchantRepository extends JpaRepository<Merchant, UUID> {

    Optional<Merchant> findByIdentifierIgnoreCaseAndActiveTrue(String identifier);

    List<Merchant> findByActiveTrueOrderByName();
}

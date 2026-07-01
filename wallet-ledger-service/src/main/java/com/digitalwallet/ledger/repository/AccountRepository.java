package com.digitalwallet.ledger.repository;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    /**
     * Loads an account under a pessimistic write lock ({@code SELECT … FOR UPDATE}).
     * The transfer path acquires the two accounts via this finder in a deterministic
     * order (ascending id) so opposing transfers serialize instead of deadlocking
     * (ADR-0007, docs/03-ledger-design.md §6).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    /** A caller's own wallets (oldest first) — powers the customer Home (docs/15 §11.4). */
    List<Account> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    // Recipient resolution by human handle (B2, docs/17).
    Optional<Account> findByWalletNumber(String walletNumber);

    Optional<Account> findFirstByOwnerNameIgnoreCaseAndCurrencyAndStatusOrderByCreatedAtAsc(
            String ownerName, String currency, AccountStatus status);
}

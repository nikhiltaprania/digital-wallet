package com.digitalwallet.ledger.repository;

import com.digitalwallet.ledger.domain.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** Statement view: entries for one account, newest first (indexed). */
    Page<LedgerEntry> findByAccountIdOrderByCreatedAtDescIdDesc(UUID accountId, Pageable pageable);

    /** All entries (both sides) of a set of transactions — used to find counterparties (B3). */
    List<LedgerEntry> findByTransactionIdIn(Collection<UUID> transactionIds);
}

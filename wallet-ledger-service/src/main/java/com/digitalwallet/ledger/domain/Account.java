package com.digitalwallet.ledger.domain;

import com.digitalwallet.ledger.exception.WalletStateException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * An account / wallet. Holds a materialized {@code balance} (minor units) that is
 * authoritative for write decisions, protected by an optimistic-lock {@code version}
 * (ADR-0002, ADR-0007). The non-negative rule for USER wallets is enforced in
 * {@link #debit(long)} here AND by a DB CHECK constraint as a backstop.
 */
@Entity
@Table(name = "account")
public class Account {

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    /** Denormalized owner handle (username) for display — auth remains the source of truth (docs/17). */
    @Column(name = "owner_name")
    private String ownerName;

    /** Human, shareable wallet number (the "account number" the user gives out to receive money). */
    @Column(name = "wallet_number")
    private String walletNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private AccountType type;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AccountStatus status;

    @Column(name = "balance", nullable = false)
    private long balance;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
        // for JPA
    }

    public static Account open(UUID ownerId, String ownerName, AccountType type, String currency) {
        Account a = new Account();
        a.id = UUID.randomUUID();
        a.ownerId = ownerId;
        a.ownerName = ownerName;
        a.type = type;
        a.currency = currency;
        a.status = AccountStatus.ACTIVE;
        a.balance = 0L;
        a.walletNumber = type == AccountType.USER ? generateWalletNumber() : null;
        Instant now = Instant.now();
        a.createdAt = now;
        a.updatedAt = now;
        return a;
    }

    /** An 11-digit wallet number. Uniqueness is backstopped by a DB index. */
    private static String generateWalletNumber() {
        return Long.toString(ThreadLocalRandom.current().nextLong(10_000_000_000L, 100_000_000_000L));
    }

    /** Subtracts from balance. USER accounts may not go negative (SYSTEM may). */
    public void debit(long amount) {
        if (type == AccountType.USER && balance - amount < 0) {
            throw new IllegalStateException("debit would make USER account negative");
        }
        this.balance -= amount;
        this.updatedAt = Instant.now();
    }

    public void credit(long amount) {
        this.balance += amount;
        this.updatedAt = Instant.now();
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    // ----------------------------------------------------------------- lifecycle (R3)
    // Wallets are never deleted (the immutable ledger and audit trail must survive). They
    // are frozen (reversible hold), unfrozen, or closed (terminal, requires a zero balance).

    /** Reversible hold: blocks money in/out until unfrozen. */
    public void freeze() {
        if (status != AccountStatus.ACTIVE) {
            throw new WalletStateException("Only an active wallet can be frozen");
        }
        this.status = AccountStatus.FROZEN;
        this.updatedAt = Instant.now();
    }

    public void unfreeze() {
        if (status != AccountStatus.FROZEN) {
            throw new WalletStateException("Only a frozen wallet can be unfrozen");
        }
        this.status = AccountStatus.ACTIVE;
        this.updatedAt = Instant.now();
    }

    /** Permanently close the wallet — only when empty, and never reopened. */
    public void close() {
        if (status == AccountStatus.CLOSED) {
            throw new WalletStateException("Wallet is already closed");
        }
        if (balance != 0) {
            throw new WalletStateException("Wallet must have a zero balance to close");
        }
        this.status = AccountStatus.CLOSED;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public String getWalletNumber() {
        return walletNumber;
    }

    public AccountType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public long getBalance() {
        return balance;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

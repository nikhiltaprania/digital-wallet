package com.digitalwallet.ledger;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.PostTransactionCommand;
import com.digitalwallet.ledger.support.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The ledger is append-only (docs/03-ledger-design.md §8): a posted entry can
 * never be updated or deleted. Enforced by a DB trigger, so this verifies the
 * storage-level guarantee — not just application discipline.
 */
@SpringBootTest
class AppendOnlyLedgerIT extends AbstractPostgresIT {

    @Autowired
    private LedgerService ledger;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void ledgerEntriesCannotBeUpdatedOrDeleted() {
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "USD");
        Account user = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
        ledger.postTransaction(new PostTransactionCommand(
                system.getId(), user.getId(), 10_000L, "USD", TransactionType.DEPOSIT, "seed"));

        Long entryId = jdbc.queryForObject("SELECT id FROM ledger_entry LIMIT 1", Long.class);
        assertThat(entryId).isNotNull();

        assertThatThrownBy(() ->
                jdbc.update("UPDATE ledger_entry SET amount = amount + 1 WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");

        assertThatThrownBy(() ->
                jdbc.update("DELETE FROM ledger_entry WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");

        // The entry is still there, unchanged.
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_entry WHERE id = ?", Integer.class, entryId);
        assertThat(count).isEqualTo(1);
    }
}

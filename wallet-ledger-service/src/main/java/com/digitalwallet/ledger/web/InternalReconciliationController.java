package com.digitalwallet.ledger.web;

import com.digitalwallet.ledger.web.dto.ReconciliationSummary;
import com.digitalwallet.ledger.web.dto.ReconciliationSummary.LedgerTxnView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Internal read API for reconciliation (ROLE_SERVICE). Exposes the ledger facts the
 * reconciliation service re-derives the books from — without granting cross-service DB
 * access. Read-only.
 */
@RestController
@RequestMapping("/internal/v1/reconciliation")
public class InternalReconciliationController {

    private static final String SETTLEMENT_ACCOUNT_ID = "00000000-0000-0000-0000-000000000001";

    private final JdbcTemplate jdbc;

    public InternalReconciliationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/summary")
    public ReconciliationSummary summary() {
        Long settlement = jdbc.queryForObject(
                "SELECT balance FROM account WHERE id = ?::uuid", Long.class, SETTLEMENT_ACCOUNT_ID);
        Long total = jdbc.queryForObject("SELECT COALESCE(SUM(balance), 0) FROM account", Long.class);

        // amount per transaction = the (single) DEBIT entry amount for that transaction.
        List<LedgerTxnView> transactions = jdbc.query(
                "SELECT t.id, t.type, t.status, t.reference, "
                        + "COALESCE((SELECT e.amount FROM ledger_entry e "
                        + "          WHERE e.transaction_id = t.id AND e.direction = 'DEBIT' LIMIT 1), 0) AS amount "
                        + "FROM ledger_transaction t ORDER BY t.created_at",
                (rs, n) -> new LedgerTxnView(
                        UUID.fromString(rs.getString("id")), rs.getString("type"),
                        rs.getString("status"), rs.getLong("amount"), rs.getString("reference")));

        return new ReconciliationSummary(
                settlement == null ? 0 : settlement, total == null ? 0 : total, transactions);
    }
}

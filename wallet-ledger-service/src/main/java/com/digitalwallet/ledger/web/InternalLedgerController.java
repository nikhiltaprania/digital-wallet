package com.digitalwallet.ledger.web;

import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.service.TransferCommand;
import com.digitalwallet.ledger.service.TransferResult;
import com.digitalwallet.ledger.service.TransferService;
import com.digitalwallet.ledger.web.dto.InternalMoveRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Internal, service-to-service money movement for the payment saga (docs/04). These
 * are NOT exposed at the gateway and would require a service identity in production
 * (docs/08 §3). A debit moves wallet -> PSP-settlement; a reversal moves it back. Both
 * are idempotent on the saga-derived Idempotency-Key, so re-driven saga steps are safe.
 */
@RestController
@RequestMapping("/internal/v1")
public class InternalLedgerController {

    /** Well-known PSP-settlement account seeded by V4. */
    static final UUID PSP_SETTLEMENT_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final TransferService transferService;

    public InternalLedgerController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping("/debits")
    public ResponseEntity<String> debit(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @Valid @RequestBody InternalMoveRequest request) {
        TransferCommand command = new TransferCommand(
                request.walletId(), PSP_SETTLEMENT_ACCOUNT_ID, request.amount(),
                request.currency(), request.reference());
        // Debit moves the user's wallet -> settlement, so the wallet must be owned by
        // the user the orchestration is acting for.
        TransferResult result = transferService.internalTransfer(
                idempotencyKey, command, TransactionType.WITHDRAWAL, request.ownerId());
        return body(result);
    }

    @PostMapping("/reversals")
    public ResponseEntity<String> reverse(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                          @Valid @RequestBody InternalMoveRequest request) {
        TransferCommand command = new TransferCommand(
                PSP_SETTLEMENT_ACCOUNT_ID, request.walletId(), request.amount(),
                request.currency(), request.reference());
        // Reversal is system-sourced (settlement -> wallet); no user-ownership check.
        TransferResult result = transferService.internalTransfer(
                idempotencyKey, command, TransactionType.REVERSAL, null);
        return body(result);
    }

    private static ResponseEntity<String> body(TransferResult result) {
        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Idempotency-Replayed", Boolean.toString(result.replayed()))
                .body(result.body());
    }
}

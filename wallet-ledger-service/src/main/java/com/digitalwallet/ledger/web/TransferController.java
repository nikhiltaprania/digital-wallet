package com.digitalwallet.ledger.web;

import com.digitalwallet.ledger.event.TransferEventPublisher;
import com.digitalwallet.ledger.security.AuthSupport;
import com.digitalwallet.ledger.security.StepUpAuthorization;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.TransferCommand;
import com.digitalwallet.ledger.service.TransferResult;
import com.digitalwallet.ledger.service.TransferService;
import com.digitalwallet.ledger.web.dto.RecipientResponse;
import com.digitalwallet.ledger.web.dto.TransferRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Idempotent wallet-to-wallet transfers (docs/04-api-contracts.md). Requires an
 * {@code Idempotency-Key}; a repeated key returns the original result and moves
 * money exactly once. The response body is returned verbatim on replay (so a
 * replay is byte-identical), with {@code X-Idempotency-Replayed} indicating which.
 */
@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {

    private final TransferService transferService;
    private final LedgerService ledger;
    private final TransferEventPublisher transferEvents;
    private final StepUpAuthorization stepUp;

    public TransferController(TransferService transferService, LedgerService ledger,
                             TransferEventPublisher transferEvents,
                             StepUpAuthorization stepUp) {
        this.transferService = transferService;
        this.ledger = ledger;
        this.transferEvents = transferEvents;
        this.stepUp = stepUp;
    }

    /**
     * Resolve a recipient handle (username or wallet number) to a display identity, so the
     * sender can confirm WHO they're paying before sending (C-series). 404 if no match.
     */
    @GetMapping("/recipient")
    public RecipientResponse lookupRecipient(@AuthenticationPrincipal Jwt jwt,
                                             @RequestParam String handle,
                                             @RequestParam(defaultValue = "INR") String currency) {
        return RecipientResponse.from(ledger.resolveRecipient(handle.trim(), currency));
    }

    @PostMapping
    public ResponseEntity<String> transfer(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Txn-Authorization", required = false) String stepUpToken,
            @Valid @RequestBody TransferRequest request) {

        // Second factor: require a fresh PIN-backed step-up token for the acting user (P1, docs/18).
        stepUp.require(stepUpToken, jwt.getSubject());

        // Resolve the recipient by human handle (username / wallet number) when provided;
        // otherwise use the explicit destination account id (B2, docs/17).
        java.util.UUID destinationId;
        if (request.recipient() != null && !request.recipient().isBlank()) {
            destinationId = ledger.resolveRecipient(request.recipient().trim(), request.currency()).getId();
        } else if (request.destinationAccountId() != null) {
            destinationId = request.destinationAccountId();
        } else {
            throw new IllegalArgumentException("Provide a recipient (username or wallet number)");
        }

        TransferCommand command = new TransferCommand(
                request.sourceAccountId(),
                destinationId,
                request.amount(),
                request.currency(),
                request.reference());

        // Ownership of the source account is enforced against the authenticated subject.
        TransferResult result = transferService.transfer(idempotencyKey, AuthSupport.subject(jwt), command);

        // Notify both parties — but only once (not on an idempotent replay) (B4, docs/17).
        if (!result.replayed()) {
            transferEvents.transferCompleted(
                    ledger.getAccount(command.sourceAccountId()),
                    ledger.getAccount(destinationId),
                    command.amount(), command.currency(), command.reference());
        }

        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Idempotency-Replayed", Boolean.toString(result.replayed()))
                .body(result.body());
    }
}

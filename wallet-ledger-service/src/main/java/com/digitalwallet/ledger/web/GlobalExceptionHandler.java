package com.digitalwallet.ledger.web;

import com.digitalwallet.ledger.exception.AccountNotFoundException;
import com.digitalwallet.ledger.exception.ConcurrencyConflictException;
import com.digitalwallet.ledger.exception.CurrencyMismatchException;
import com.digitalwallet.ledger.exception.IdempotencyConflictException;
import com.digitalwallet.ledger.exception.InactiveAccountException;
import com.digitalwallet.ledger.exception.InsufficientFundsException;
import com.digitalwallet.ledger.exception.NotAccountOwnerException;
import com.digitalwallet.ledger.exception.RecipientNotFoundException;
import com.digitalwallet.ledger.exception.WalletStateException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * Translates domain and request errors into RFC-7807 {@code application/problem+json}
 * responses (docs/04-api-contracts.md). Internal details and stack traces are never
 * leaked to clients (docs/08-security §5).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleNotFound(AccountNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", ex.getMessage(), "account-not-found");
    }

    @ExceptionHandler(RecipientNotFoundException.class)
    public ProblemDetail handleRecipientNotFound(RecipientNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Recipient not found", ex.getMessage(), "recipient-not-found");
    }

    @ExceptionHandler(InsufficientFundsException.class)
    public ProblemDetail handleInsufficientFunds(InsufficientFundsException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Insufficient funds", ex.getMessage(), "insufficient-funds");
    }

    @ExceptionHandler(CurrencyMismatchException.class)
    public ProblemDetail handleCurrencyMismatch(CurrencyMismatchException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Currency mismatch", ex.getMessage(), "currency-mismatch");
    }

    @ExceptionHandler(InactiveAccountException.class)
    public ProblemDetail handleInactive(InactiveAccountException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Account not active", ex.getMessage(), "account-not-active");
    }

    @ExceptionHandler(ConcurrencyConflictException.class)
    public ProblemDetail handleConflict(ConcurrencyConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Concurrency conflict", ex.getMessage(), "concurrency-conflict");
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Idempotency key conflict", ex.getMessage(), "idempotency-conflict");
    }

    @ExceptionHandler(NotAccountOwnerException.class)
    public ProblemDetail handleNotOwner(NotAccountOwnerException ex) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), "not-account-owner");
    }

    @ExceptionHandler(WalletStateException.class)
    public ProblemDetail handleWalletState(WalletStateException ex) {
        return problem(HttpStatus.CONFLICT, "Invalid wallet state", ex.getMessage(), "invalid-wallet-state");
    }

    /** Bean-validation failures become a tidy "field: message" detail — never the raw
     *  framework dump (which would leak internal method signatures to the client). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return problem(HttpStatus.BAD_REQUEST, "Invalid request",
                detail.isBlank() ? "Request validation failed" : detail, "invalid-request");
    }

    @ExceptionHandler({
            MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class
    })
    public ProblemDetail handleBadRequest(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage(), "invalid-request");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail, String code) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        pd.setProperty("code", code);
        return pd;
    }
}

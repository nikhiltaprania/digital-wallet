package com.digitalwallet.reconciliation.web;

import com.digitalwallet.reconciliation.service.ReconciliationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ReconciliationExceptionHandler {

    @ExceptionHandler(RunNotFoundException.class)
    public ProblemDetail handleNotFound(RunNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ReconciliationException.class)
    public ProblemDetail handleFailure(ReconciliationException ex) {
        // A source was unreachable / a run failed — surface as 502 (upstream issue).
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }
}

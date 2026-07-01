package com.digitalwallet.psp.web;

import com.digitalwallet.psp.service.ChargeNotFoundException;
import com.digitalwallet.psp.service.PspException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class PspExceptionHandler {

    @ExceptionHandler(PspException.class)
    public ProblemDetail handleProviderError(PspException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
    }

    @ExceptionHandler(ChargeNotFoundException.class)
    public ProblemDetail handleNotFound(ChargeNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}

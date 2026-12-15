package com.shopsphere.exception;

import org.springframework.http.HttpStatus;

public class DuplicatePaymentException extends ApiException {

    public DuplicatePaymentException(String message) {
        super(HttpStatus.CONFLICT, "DUPLICATE_PAYMENT", message);
    }
}

package com.lucabrasi.backend.service;

/** A wrong delivery code. Listed in noRollbackFor so the failed attempt is still counted. */
public class InvalidDeliveryCodeException extends IllegalArgumentException {
    public InvalidDeliveryCodeException(String message) { super(message); }
}

package com.urlshortener.exception;

public class ShortCodeAlreadyExistsException extends RuntimeException {

    public ShortCodeAlreadyExistsException(String shortCode) {
        super("Short code already in use: " + shortCode);
    }

    public ShortCodeAlreadyExistsException(String shortCode, Throwable cause) {
        super("Short code already in use: " + shortCode, cause);
    }
}

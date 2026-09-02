package com.food.backend.exception;

/** register ด้วย email ที่มีอยู่แล้ว → 409. */
public class EmailAlreadyExistsException extends RuntimeException {
    public EmailAlreadyExistsException(String email) {
        super("email already registered: " + email);
    }
}

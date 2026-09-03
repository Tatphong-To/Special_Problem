package com.food.backend.exception;

/** resource ที่ขอไม่มีอยู่ → 404. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String what) {
        super(what + " not found");
    }
}

package com.freeutils.homeautomation.exception;

public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException() {
        super("Too many attempts");
    }
}

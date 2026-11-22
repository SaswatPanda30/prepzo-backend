
package com.prepzo.backend.exception;

public class MaxResumeLimitException extends RuntimeException {

    public MaxResumeLimitException(String message) {
        super(message);
    }
}

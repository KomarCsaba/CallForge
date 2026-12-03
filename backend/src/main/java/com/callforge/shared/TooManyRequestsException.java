package com.callforge.shared;

import java.time.Duration;

/** Rate limit or lockout; answered with 429 and a Retry-After header. */
public class TooManyRequestsException extends RuntimeException {

    private final Duration retryAfter;
    private final String code;

    public TooManyRequestsException(String code, String message, Duration retryAfter) {
        super(message);
        this.code = code;
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }

    public String code() {
        return code;
    }
}

package com.callforge.shared;

/** An external service the request depends on is not configured or did not answer usefully (HTTP 503). */
public class ServiceUnavailableException extends RuntimeException {

    private final String code;

    public ServiceUnavailableException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}

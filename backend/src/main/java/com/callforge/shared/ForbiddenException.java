package com.callforge.shared;

public class ForbiddenException extends RuntimeException {

    private final String code;

    public ForbiddenException(String message) {
        this("forbidden", message);
    }

    /** A machine-readable code lets the UI react, e.g. {@code workspace-suspended}. */
    public ForbiddenException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}

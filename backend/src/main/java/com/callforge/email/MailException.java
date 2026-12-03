package com.callforge.email;

/** A provider call failed; the message is safe to show (no tokens). */
class MailException extends RuntimeException {
    MailException(String message) {
        super(message);
    }

    MailException(String message, Throwable cause) {
        super(message, cause);
    }
}

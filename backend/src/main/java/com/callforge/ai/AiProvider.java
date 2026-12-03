package com.callforge.ai;

/** A language model that answers with a structured record. */
interface AiProvider {

    boolean configured();

    <T> Result<T> generate(String system, String user, Class<T> type);

    record Result<T>(T value, long inputTokens, long outputTokens) {
    }

    /** The model declined, ran out of tokens or could not be reached; {@code code} is the API error code. */
    class AiException extends RuntimeException {
        private final String code;

        AiException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        String code() {
            return code;
        }
    }
}

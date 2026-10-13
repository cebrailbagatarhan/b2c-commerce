package com.harf29.commerce.search;

public class SearchEngineUnavailableException extends RuntimeException {
    private final boolean transientFailure;

    public SearchEngineUnavailableException(String message) {
        this(message, true);
    }

    public SearchEngineUnavailableException(String message, Throwable cause) {
        super(message, cause);
        this.transientFailure = true;
    }

    /** @param transientFailure false for failures that retrying will not fix (for example HTTP 4xx). */
    public SearchEngineUnavailableException(String message, boolean transientFailure) {
        super(message);
        this.transientFailure = transientFailure;
    }

    public boolean transientFailure() {
        return transientFailure;
    }
}

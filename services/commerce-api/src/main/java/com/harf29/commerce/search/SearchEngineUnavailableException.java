package com.harf29.commerce.search;

public class SearchEngineUnavailableException extends RuntimeException {
    public SearchEngineUnavailableException(String message) {
        super(message);
    }

    public SearchEngineUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

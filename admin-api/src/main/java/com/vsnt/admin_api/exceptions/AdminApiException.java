package com.vsnt.admin_api.exceptions;

public class AdminApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final boolean retryable;

    public AdminApiException(int status, String code, boolean retryable) {
        super(code);
        this.status = status;
        this.code = code;
        this.retryable = retryable;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public boolean isRetryable() {
        return retryable;
    }
}

package io.github.tenon.core.provider;

public class ModelException extends RuntimeException {

    private final String code;
    private final boolean retryable;
    private final Integer statusCode;

    public ModelException(String code, String message, boolean retryable, Integer statusCode, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.retryable = retryable;
        this.statusCode = statusCode;
    }

    public static ModelException aborted() {
        return new ModelException("aborted", "Request aborted", false, null, null);
    }

    public static ModelException timeout(String message, Throwable cause) {
        return new ModelException("timeout", message, true, null, cause);
    }

    public static ModelException network(String message, Throwable cause) {
        return new ModelException("network_error", message, true, null, cause);
    }

    public static ModelException http(int statusCode, String body) {
        boolean retryable = statusCode == 408 || statusCode == 429 || statusCode >= 500;
        String detail = body == null ? "" : body.strip();
        if (detail.length() > 500) {
            detail = detail.substring(0, 500) + "...";
        }
        String message = "HTTP " + statusCode + (detail.isEmpty() ? "" : ": " + detail);
        return new ModelException("http_" + statusCode, message, retryable, statusCode, null);
    }

    public static ModelException invalidResponse(String message, Throwable cause) {
        return new ModelException("invalid_response", message, false, null, cause);
    }

    public String code() {
        return code;
    }

    public boolean retryable() {
        return retryable;
    }

    public Integer statusCode() {
        return statusCode;
    }
}

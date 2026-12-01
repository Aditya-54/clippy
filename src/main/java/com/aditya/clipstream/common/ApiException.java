package com.aditya.clipstream.common;

/**
 * Sealed hierarchy of domain errors. The exception handler maps it with an exhaustive
 * pattern-matching switch, so adding a new error type without an HTTP mapping won't compile.
 */
public sealed abstract class ApiException extends RuntimeException
        permits ApiException.NotFound, ApiException.Conflict, ApiException.BadRequest, ApiException.QuotaExceeded {

    protected ApiException(String message) {
        super(message);
    }

    public static final class NotFound extends ApiException {
        public NotFound(String message) { super(message); }
    }

    public static final class Conflict extends ApiException {
        public Conflict(String message) { super(message); }
    }

    public static final class BadRequest extends ApiException {
        public BadRequest(String message) { super(message); }
    }

    public static final class QuotaExceeded extends ApiException {
        public QuotaExceeded(String message) { super(message); }
    }
}

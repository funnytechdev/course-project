package edu.cvmatch.web;

import org.springframework.http.HttpStatus;

/** Error code for a bare HTTP status, when no more specific code is known (container-level errors). */
public final class ErrorCodes {

    private ErrorCodes() {
    }

    public static String forStatus(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "invalid_request";
            case UNAUTHORIZED -> "unauthorized";
            case FORBIDDEN -> "forbidden";
            case NOT_FOUND -> "not_found";
            case METHOD_NOT_ALLOWED -> "method_not_allowed";
            case CONTENT_TOO_LARGE -> "payload_too_large";
            case UNSUPPORTED_MEDIA_TYPE -> "unsupported_media_type";
            case REQUEST_HEADER_FIELDS_TOO_LARGE -> "headers_too_large";
            case SERVICE_UNAVAILABLE -> "not_ready";
            default -> status.is4xxClientError() ? "invalid_request" : "internal_error";
        };
    }

    public static String messageFor(HttpStatus status) {
        return status.is5xxServerError() ? "Internal error" : status.getReasonPhrase();
    }
}

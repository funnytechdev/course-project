package edu.cvmatch.web;

import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * An expected, client-visible failure. Rendered by {@link ApiErrorWriter} as
 * {@code {"error":{"code","message","field","request_id"}}}.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String field;
    private final Map<String, String> headers;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null, Map.of());
    }

    public ApiException(HttpStatus status, String code, String message, String field) {
        this(status, code, message, field, Map.of());
    }

    public ApiException(HttpStatus status, String code, String message, String field, Map<String, String> headers) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
        this.field = field;
        this.headers = Map.copyOf(headers);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }

    public Map<String, String> headers() {
        return headers;
    }

    // ---- The error catalogue. Codes and English messages follow the reference
    // ---- (after-lesson-02); codes marked NEW are additions of this implementation.

    public static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Valid session required");
    }

    /** NEW: the session existed but its lifetime is over. */
    public static ApiException tokenExpired() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "token_expired", "Session expired; sign in again");
    }

    public static ApiException invalidLogin() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "invalid_login", "Invalid login");
    }

    /** NEW: too many failed logins; {@code Retry-After} carries the wait in seconds. */
    public static ApiException tooManyAttempts(long retryAfterSeconds) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "too_many_attempts",
                "Too many failed login attempts; retry later", null,
                Map.of("Retry-After", Long.toString(retryAfterSeconds)));
    }

    public static ApiException invalidInput(String message, String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, "invalid_input", message, field);
    }

    public static ApiException unsupportedMediaType(String expected) {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", "Expected " + expected);
    }

    public static ApiException payloadTooLarge() {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", "Request body too large");
    }

    public static ApiException invalidId() {
        return new ApiException(HttpStatus.BAD_REQUEST, "invalid_id", "Invalid analysis id", "analysis_id");
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "not_found", message);
    }

    /** NEW (the reference answers 404 here): the record exists but belongs to another user. */
    public static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "forbidden", "Analysis belongs to another user");
    }

    /** The resume part is larger than the configured limit (reference code and message). */
    public static ApiException fileTooLarge() {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "invalid_file", "resume file too large", "resume_file");
    }

    /** NEW (the reference only checks the .txt suffix): content is not UTF-8 text. */
    public static ApiException unsupportedFile() {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_file",
                "Загрузите резюме текстовым файлом: обычный текст в кодировке UTF-8 (PDF, DOCX и картинки не поддерживаются).",
                "resume_file");
    }

    /** NEW (the reference answers 413/400 here): the file has no text at all. */
    public static ApiException emptyFile() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "empty_file",
                "В файле резюме нет текста. Загрузите файл, в котором есть текст резюме.",
                "resume_file");
    }

    public static ApiException dependencyFailed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "dependency_failed", "Scoring dependency failed");
    }

    public static ApiException dependencyFailed(String category) {
        return new ApiException(HttpStatus.BAD_GATEWAY, "dependency_failed", "Scoring dependency failed",
                null, Map.of("X-Score-Failure", category));
    }

    public static ApiException operationFailed(String code, String message) {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, code, message);
    }
}

package edu.cvmatch.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps every exception that reaches Spring MVC — ours and the framework's own
 * 404/405/415/406/multipart errors — to the single JSON error body.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ApiErrorWriter writer;

    public ApiExceptionHandler(ApiErrorWriter writer) {
        this.writer = writer;
    }

    @ExceptionHandler(ApiException.class)
    void api(ApiException e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (e.status().is5xxServerError()) {
            log.error("operation failed: code={} cause={}", e.code(), e.getCause() == null ? "-" : e.getCause().toString());
        }
        writer.write(request, response, e);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    void notFound(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        writer.write(request, response, ApiException.notFound("Resource not found"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    void methodNotAllowed(HttpRequestMethodNotSupportedException e, HttpServletRequest request,
                          HttpServletResponse response) throws IOException {
        Set<HttpMethod> allowed = e.getSupportedHttpMethods();
        Map<String, String> headers = allowed == null || allowed.isEmpty() ? Map.of()
                : Map.of("Allow", allowed.stream().map(HttpMethod::name).sorted().collect(Collectors.joining(", ")));
        writer.write(request, response, HttpStatus.METHOD_NOT_ALLOWED, "method_not_allowed",
                "Method not allowed", null, headers);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    void unsupportedMediaType(HttpMediaTypeNotSupportedException e, HttpServletRequest request,
                              HttpServletResponse response) throws IOException {
        String expected = e.getSupportedMediaTypes().isEmpty() ? MediaType.APPLICATION_JSON_VALUE
                : e.getSupportedMediaTypes().getFirst().toString();
        writer.write(request, response, ApiException.unsupportedMediaType(expected));
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    void notAcceptable(HttpMediaTypeNotAcceptableException e, HttpServletRequest request,
                       HttpServletResponse response) throws IOException {
        writer.write(request, response, HttpStatus.NOT_ACCEPTABLE, "not_acceptable",
                "Only application/json responses are available", null, Map.of());
    }

    /** Size limits enforced by the servlet container while streaming the upload. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    void uploadTooLarge(MaxUploadSizeExceededException e, HttpServletRequest request,
                        HttpServletResponse response) throws IOException {
        writer.write(request, response, causedByFileLimit(e) ? ApiException.fileTooLarge() : ApiException.payloadTooLarge());
    }

    @ExceptionHandler(MultipartException.class)
    void malformedMultipart(MultipartException e, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        writer.write(request, response, ApiException.invalidInput("Malformed multipart body", null));
    }

    /** Last resort: an unexpected failure. Logged with the request id; no details leak. */
    @ExceptionHandler(Exception.class)
    void unexpected(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.error("unexpected failure", e);
        writer.write(request, response, ApiException.operationFailed("internal_error", "Internal error"));
    }

    private static boolean causedByFileLimit(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getClass().getSimpleName().contains("FileSizeLimitExceeded")) {
                return true;
            }
        }
        return false;
    }
}

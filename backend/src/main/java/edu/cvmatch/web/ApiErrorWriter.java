package edu.cvmatch.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the single error body used by every non-2xx response. It writes bytes
 * directly (no content negotiation), so an unusual Accept header can never turn
 * an error into a second error.
 */
@Component
public class ApiErrorWriter {

    private final JsonMapper json;

    public ApiErrorWriter(JsonMapper json) {
        this.json = json;
    }

    public record ErrorBody(@JsonProperty("error") ErrorDetail error) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ErrorDetail(
            @JsonProperty("code") String code,
            @JsonProperty("message") String message,
            @JsonProperty("field") String field,
            @JsonProperty("request_id") String requestId) {
    }

    public void write(HttpServletRequest request, HttpServletResponse response, ApiException error) throws IOException {
        write(request, response, error.status(), error.code(), error.getMessage(), error.field(), error.headers());
    }

    public void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                      String code, String message, String field, Map<String, String> headers) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        String requestId = RequestIdFilter.currentId(request);
        response.resetBuffer();
        response.setStatus(status.value());
        RequestIdFilter.applyHeaders(response, requestId);
        headers.forEach(response::setHeader);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        byte[] body = json.writeValueAsBytes(new ErrorBody(new ErrorDetail(code, message, field, requestId)));
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }
}

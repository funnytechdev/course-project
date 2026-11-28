package edu.cvmatch.web;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Replaces Spring Boot's whitelabel/BasicErrorController: whatever reaches the
 * container's error page (a failure in a filter, response.sendError, ...) gets the
 * same JSON body as the API errors.
 */
@Controller
public class JsonErrorController implements ErrorController {

    private final ApiErrorWriter writer;

    public JsonErrorController(ApiErrorWriter writer) {
        this.writer = writer;
    }

    @RequestMapping("${server.error.path:/error}")
    void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object rawStatus = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        if (rawStatus == null) {
            // A client asked for /error directly: there is no such API resource.
            writer.write(request, response, ApiException.notFound("Resource not found"));
            return;
        }
        HttpStatus status = resolveStatus(rawStatus);
        Object exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        if (status == HttpStatus.CONTENT_TOO_LARGE || exception != null && exception.toString().contains("SizeLimitExceeded")) {
            writer.write(request, response, ApiException.payloadTooLarge());
            return;
        }
        String code = ErrorCodes.forStatus(status);
        String message = ErrorCodes.messageFor(status);
        writer.write(request, response, status, code, message, null, Map.of());
    }

    private static HttpStatus resolveStatus(Object raw) {
        if (raw instanceof Integer value) {
            HttpStatus status = HttpStatus.resolve(value);
            if (status != null && (status.is4xxClientError() || status.is5xxServerError())) {
                return status;
            }
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }
}

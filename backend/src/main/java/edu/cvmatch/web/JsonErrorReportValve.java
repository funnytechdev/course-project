package edu.cvmatch.web;

import java.io.IOException;
import java.io.Writer;
import java.util.UUID;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.http.HttpStatus;

/**
 * Replaces Tomcat's HTML error page for errors the container produces before the
 * request reaches Spring (malformed URI or percent-encoding, encoded '/', oversized
 * headers...). Writes the same JSON error body as the API.
 */
public class JsonErrorReportValve extends ErrorReportValve {

    @Override
    protected void report(Request request, Response response, Throwable throwable) {
        int statusCode = response.getStatus();
        if (statusCode < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) {
            return;
        }
        HttpStatus status = HttpStatus.resolve(statusCode);
        if (status == null) {
            status = statusCode >= 500 ? HttpStatus.INTERNAL_SERVER_ERROR : HttpStatus.BAD_REQUEST;
        }
        Object fromFilter = request.getAttribute(RequestIdFilter.ATTRIBUTE);
        String requestId = fromFilter instanceof String id ? id : UUID.randomUUID().toString();
        String body = "{\"error\":{\"code\":\"" + ErrorCodes.forStatus(status)
                + "\",\"message\":\"" + ErrorCodes.messageFor(status)
                + "\",\"field\":null,\"request_id\":\"" + requestId + "\"}}";
        try {
            response.setHeader(RequestIdFilter.HEADER, requestId);
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            Writer writer = response.getReporter();
            if (writer != null) {
                writer.write(body);
                response.finishResponse();
            }
        } catch (IOException | IllegalStateException e) {
            // The connection is already broken; nothing more can be sent.
        }
    }
}

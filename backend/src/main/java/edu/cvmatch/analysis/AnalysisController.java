package edu.cvmatch.analysis;

import edu.cvmatch.auth.AuthenticatedUser;
import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.web.ApiException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.util.WebUtils;

@RestController
public class AnalysisController {

    static final String RESUME_FIELD = "resume_file";
    static final String VACANCY_FIELD = "vacancy_text";
    static final int VACANCY_MAX_CHARS = 20_000;
    private static final Pattern ID = Pattern.compile("^[1-9][0-9]{0,18}$");
    private static final String SHAPE_MESSAGE = "Expected exactly one resume_file and one vacancy_text";
    private static final String VACANCY_MESSAGE = "vacancy_text must contain 1–20000 UTF-8 characters";

    private final AnalysisService service;
    private final long maxFileBytes;
    private final long maxRequestBytes;

    public AnalysisController(AnalysisService service, CvMatchProperties properties) {
        this.service = service;
        this.maxFileBytes = properties.upload().maxFileSize().toBytes();
        this.maxRequestBytes = properties.upload().maxRequestSize().toBytes();
    }

    /**
     * The session was already checked by AuthInterceptor; multipart parsing is lazy,
     * so nothing of the body has been read yet. Checks, in order: media type (415),
     * declared size (413), form shape (400), file size (413), file content (415/422),
     * vacancy text (400).
     */
    @PostMapping("/api/v1/analyses")
    ResponseEntity<AnalysisResponse> create(AuthenticatedUser caller, HttpServletRequest request)
            throws IOException, ServletException {
        requireMultipart(request);
        if (request.getContentLengthLong() > maxRequestBytes) {
            throw ApiException.payloadTooLarge();
        }
        MultipartHttpServletRequest multipart = WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
        if (multipart == null) {
            throw ApiException.invalidInput("Malformed multipart body", null);
        }
        // Triggers the (size-limited, streaming) parse; limit violations surface as
        // MaxUploadSizeExceededException -> 413, broken bodies as MultipartException -> 400.
        multipart.getMultiFileMap();
        Form form = Form.of(multipart.getParts());

        byte[] resumeBytes = readAtMost(form.resume(), maxFileBytes);
        String resumeText = ResumeContent.extractText(resumeBytes);
        String vacancyText = vacancyText(form.vacancy());

        Analysis created = service.create(caller.userId(), resumeText, vacancyText);
        return ResponseEntity.created(URI.create("/api/v1/analyses/" + created.id()))
                .body(AnalysisResponse.of(created));
    }

    @GetMapping("/api/v1/analyses")
    AnalysisResponse.ListResponse list(AuthenticatedUser caller) {
        return new AnalysisResponse.ListResponse(service.list(caller.userId()).stream().map(AnalysisResponse::of).toList());
    }

    @GetMapping("/api/v1/analyses/{analysis_id}")
    AnalysisResponse get(AuthenticatedUser caller, @PathVariable("analysis_id") String rawId) {
        return AnalysisResponse.of(service.get(caller.userId(), parseId(rawId)));
    }

    /** Positive decimal without leading zeros that fits a PostgreSQL bigint; anything else is 400 invalid_id. */
    static long parseId(String raw) {
        if (raw == null || !ID.matcher(raw).matches()) {
            throw ApiException.invalidId();
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalidId();
        }
    }

    private record Form(Part resume, Part vacancy) {

        static Form of(Collection<Part> parts) {
            List<Part> resumes = new ArrayList<>();
            List<Part> vacancies = new ArrayList<>();
            for (Part part : parts) {
                boolean isFile = part.getSubmittedFileName() != null;
                if (RESUME_FIELD.equals(part.getName()) && isFile) {
                    resumes.add(part);
                } else if (VACANCY_FIELD.equals(part.getName()) && !isFile) {
                    vacancies.add(part);
                } else {
                    throw ApiException.invalidInput(SHAPE_MESSAGE, part.getName());
                }
            }
            if (resumes.size() != 1) {
                throw ApiException.invalidInput(SHAPE_MESSAGE, RESUME_FIELD);
            }
            if (vacancies.size() != 1) {
                throw ApiException.invalidInput(SHAPE_MESSAGE, VACANCY_FIELD);
            }
            return new Form(resumes.getFirst(), vacancies.getFirst());
        }
    }

    private static void requireMultipart(HttpServletRequest request) {
        String contentType = request.getContentType();
        try {
            if (contentType != null
                    && MediaType.MULTIPART_FORM_DATA.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))) {
                return;
            }
        } catch (InvalidMediaTypeException e) {
            // an unparsable Content-Type is not multipart: 415 below
        }
        throw ApiException.unsupportedMediaType(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    /** Never reads more than {@code limit + 1} bytes of a part. */
    private static byte[] readAtMost(Part part, long limit) throws IOException {
        if (part.getSize() > limit) {
            throw ApiException.fileTooLarge();
        }
        byte[] bytes;
        try (InputStream in = part.getInputStream()) {
            bytes = in.readNBytes(Math.toIntExact(limit + 1));
        }
        if (bytes.length > limit) {
            throw ApiException.fileTooLarge();
        }
        return bytes;
    }

    private String vacancyText(Part part) throws IOException {
        byte[] bytes;
        try (InputStream in = part.getInputStream()) {
            bytes = in.readNBytes(Math.toIntExact(maxRequestBytes));
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw ApiException.invalidInput(VACANCY_MESSAGE, VACANCY_FIELD);
        }
        // Browsers serialize textarea line breaks as CRLF in multipart. Use the
        // textarea's LF representation for counting, scoring and redisplay.
        text = text.replace("\r\n", "\n");
        if (text.indexOf('\0') >= 0 || ResumeContent.isBlank(text)
                || text.codePointCount(0, text.length()) > VACANCY_MAX_CHARS) {
            throw ApiException.invalidInput(VACANCY_MESSAGE, VACANCY_FIELD);
        }
        return text;
    }
}

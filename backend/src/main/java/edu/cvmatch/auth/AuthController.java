package edu.cvmatch.auth;

import edu.cvmatch.user.UserAccount;
import edu.cvmatch.user.UserRepository;
import edu.cvmatch.web.ApiException;
import edu.cvmatch.web.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class AuthController {

    /** Login body limit, as in the reference (8 KiB). */
    static final int LOGIN_BODY_LIMIT = 8 * 1024;
    /** BCrypt looks only at the first 72 bytes; longer passwords are refused, as in the reference. */
    static final int PASSWORD_MAX_BYTES = 72;
    static final int EMAIL_MAX_LENGTH = 254;
    private static final String INVALID_INPUT = "Email and password are required";

    private final LoginService login;
    private final SessionService sessions;
    private final SessionCookies cookies;
    private final UserRepository users;
    private final ObjectReader jsonReader;

    public AuthController(LoginService login, SessionService sessions, SessionCookies cookies,
                          UserRepository users, JsonMapper json) {
        this.login = login;
        this.sessions = sessions;
        this.cookies = cookies;
        this.users = users;
        this.jsonReader = json.reader()
                .with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    /** {@code consumes}: any other Content-Type is refused by Spring itself (415, same JSON error body). */
    @PostMapping(path = "/api/v1/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    UserResponse login(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Credentials credentials = parseCredentials(readLimited(request));
        LoginService.LoginResult result = login.login(credentials.email(), credentials.password(),
                cookies.read(request), request.getRemoteAddr());
        cookies.set(response, result.session().token(), result.session().cookieMaxAge());
        return UserResponse.of(result.user());
    }

    @GetMapping("/api/v1/me")
    UserResponse me(AuthenticatedUser caller, HttpServletResponse response) {
        Optional<UserAccount> user;
        try {
            user = users.findById(caller.userId());
        } catch (DataAccessException e) {
            throw ApiException.operationFailed("user_lookup_failed", "User lookup failed");
        }
        if (user.isEmpty()) {
            // The account behind a live session is gone: end the session.
            sessions.revokeHash(caller.sessionTokenHash());
            cookies.clear(response);
            throw ApiException.unauthorized();
        }
        return UserResponse.of(user.get());
    }

    @PostMapping("/api/v1/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(AuthenticatedUser caller, HttpServletResponse response) {
        try {
            sessions.revokeHash(caller.sessionTokenHash());
        } catch (DataAccessException e) {
            throw ApiException.operationFailed("logout_failed", "Logout could not be completed");
        }
        cookies.clear(response);
    }

    private record Credentials(String email, String password) {
        @Override
        public String toString() {
            return "Credentials[password=<hidden>]";
        }
    }

    /** Refuses an oversized body by Content-Length first, then while reading: never reads more than limit + 1 bytes. */
    private static byte[] readLimited(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > LOGIN_BODY_LIMIT) {
            throw ApiException.payloadTooLarge();
        }
        byte[] body;
        try (InputStream in = request.getInputStream()) {
            body = in.readNBytes(LOGIN_BODY_LIMIT + 1);
        }
        if (body.length > LOGIN_BODY_LIMIT) {
            throw ApiException.payloadTooLarge();
        }
        return body;
    }

    private Credentials parseCredentials(byte[] body) {
        JsonNode root;
        try {
            root = jsonReader.readTree(body);
        } catch (JacksonException e) {
            throw ApiException.invalidInput(INVALID_INPUT, null);
        }
        if (root == null || !root.isObject()) {
            throw ApiException.invalidInput(INVALID_INPUT, null);
        }
        for (String name : root.propertyNames()) {
            if (!name.equals("email") && !name.equals("password")) {
                throw ApiException.invalidInput(INVALID_INPUT, name);
            }
        }
        JsonNode email = root.get("email");
        if (email == null || !email.isString()) {
            throw ApiException.invalidInput(INVALID_INPUT, "email");
        }
        String normalizedEmail = email.stringValue().strip();
        if (!normalizedEmail.contains("@") || normalizedEmail.length() > EMAIL_MAX_LENGTH) {
            throw ApiException.invalidInput(INVALID_INPUT, "email");
        }
        JsonNode password = root.get("password");
        if (password == null || !password.isString() || password.stringValue().isEmpty()
                || password.stringValue().getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw ApiException.invalidInput(INVALID_INPUT, "password");
        }
        return new Credentials(normalizedEmail, password.stringValue());
    }
}

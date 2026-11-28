package edu.cvmatch.auth;

import edu.cvmatch.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * The one access check for every protected method (registered in WebConfig for
 * /api/v1/** except login). No cookie or an unknown one -> 401 unauthorized;
 * a known but expired session -> 401 token_expired. Runs before any request body
 * is read, so an anonymous upload is refused without being parsed.
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final SessionService sessions;
    private final SessionCookies cookies;

    public AuthInterceptor(SessionService sessions, SessionCookies cookies) {
        this.sessions = sessions;
        this.cookies = cookies;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String token = cookies.read(request);
        if (token == null) {
            throw ApiException.unauthorized();
        }
        SessionService.Lookup lookup;
        try {
            lookup = sessions.lookup(token);
        } catch (DataAccessException e) {
            throw ApiException.operationFailed("session_lookup_failed", "Session could not be checked");
        }
        switch (lookup) {
            case SessionService.Lookup.Valid valid -> {
                request.setAttribute(AuthenticatedUser.ATTRIBUTE,
                        new AuthenticatedUser(valid.userId(), valid.tokenHash()));
                return true;
            }
            case SessionService.Lookup.Expired _ -> {
                cookies.clear(response);
                throw ApiException.tokenExpired();
            }
            case SessionService.Lookup.Unknown _ -> {
                cookies.clear(response);
                throw ApiException.unauthorized();
            }
        }
    }
}

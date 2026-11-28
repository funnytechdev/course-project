package edu.cvmatch.auth;

/** Who is calling: set by {@link AuthInterceptor}, injected into controller methods. */
public record AuthenticatedUser(long userId, String sessionTokenHash) {

    public static final String ATTRIBUTE = AuthenticatedUser.class.getName();

    @Override
    public String toString() {
        return "AuthenticatedUser[userId=" + userId + "]";
    }
}

package edu.cvmatch.user;

/** A stored user. {@code passwordHash} is a BCrypt hash and never leaves the server. */
public record UserAccount(long id, String email, String passwordHash) {

    @Override
    public String toString() {
        return "UserAccount[id=" + id + "]";
    }
}

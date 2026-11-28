package edu.cvmatch.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import edu.cvmatch.user.UserAccount;

/** Public {@code User}: {@code {"user_id":"1","email":"..."}} — ids are decimal strings. */
public record UserResponse(
        @JsonProperty("user_id") String userId,
        @JsonProperty("email") String email) {

    public static UserResponse of(UserAccount user) {
        return new UserResponse(Long.toString(user.id()), user.email());
    }
}

package com.healthplus.user.api;

import com.healthplus.user.domain.UserProfile;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.io.Serializable;
import java.time.Instant;

public final class UserDtos {

    private UserDtos() {
    }

    public record UserView(Long id, String email, String displayName, String locale, String status,
                           Instant createdAt) implements Serializable {
        public static UserView of(UserProfile u) {
            return new UserView(u.getId(), u.getEmail(), u.getDisplayName(), u.getLocale(),
                    u.getStatus().name(), u.getCreatedAt());
        }
    }

    public record CreateUserRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(max = 100) String displayName,
            @Pattern(regexp = "en|zh-CN") String locale) {
    }

    public record UpdateUserRequest(
            @Size(min = 1, max = 100) String displayName,
            @Pattern(regexp = "en|zh-CN") String locale) {
    }

    public record UpdateStatusRequest(@NotBlank @Pattern(regexp = "ACTIVE|DISABLED") String status) {
    }
}

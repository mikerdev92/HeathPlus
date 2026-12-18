package com.healthplus.user.api;

import com.healthplus.common.validation.Patterns;
import com.healthplus.user.domain.IssuedCid;
import com.healthplus.user.domain.UserProfile;
import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.Past;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class UserDtos {

    private UserDtos() {
    }

    public record UserView(Long id, String email, String cid, String netId, String displayName, String mobile,
                           String gender, LocalDate birthday, String job, String locale, String status,
                           Instant createdAt) implements Serializable {
        public static UserView of(UserProfile u) {
            return new UserView(u.getId(), u.getEmail(), u.getCid(), u.getNetId(), u.getDisplayName(), u.getMobile(),
                    u.getGender() == null ? null : u.getGender().name(), u.getBirthday(), u.getJob(), u.getLocale(),
                    u.getStatus().name(), u.getCreatedAt());
        }
    }

    public record UserStatsView(long total, long active, long inactive, long newInPeriod) implements Serializable {
    }

    /**
     * Internal (auth-service → user-service). Either a staff account ({@code email}) or an app user
     * ({@code cid} + {@code netId} and the registration fields).
     */
    public record CreateUserRequest(
            @Email String email,
            @NotBlank @Size(max = 100) String displayName,
            @Pattern(regexp = "en|zh-CN") String locale,
            @Pattern(regexp = Patterns.CID) String cid,
            @Pattern(regexp = Patterns.NET_ID) String netId,
            @Pattern(regexp = Patterns.MOBILE) String mobile,
            @Pattern(regexp = Patterns.GENDER) String gender,
            @Past LocalDate birthday,
            @Size(max = 100) String job) {

        public static CreateUserRequest staff(String email, String displayName, String locale) {
            return new CreateUserRequest(email, displayName, locale, null, null, null, null, null, null);
        }
    }

    public record UpdateUserRequest(
            @Size(min = 1, max = 100) String displayName,
            @Pattern(regexp = "en|zh-CN") String locale,
            @Pattern(regexp = Patterns.MOBILE) String mobile,
            @Size(max = 100) String job) {
    }

    /**
     * Admin edit of a user. Null keeps a field; an empty {@code job} clears it. A new {@code netId} (app users only)
     * also changes the Net ID used to sign in and the shop staff records linked to it.
     */
    public record AdminUpdateUserRequest(
            @Size(min = 1, max = 100) String displayName,
            @Pattern(regexp = Patterns.MOBILE) String mobile,
            @Pattern(regexp = Patterns.GENDER) String gender,
            @Past LocalDate birthday,
            @Size(max = 100) String job,
            @Pattern(regexp = "en|zh-CN") String locale,
            @Pattern(regexp = Patterns.NET_ID) String netId) {
    }

    public record CidStatusRequest(@NotBlank @Pattern(regexp = "AVAILABLE|REVOKED") String status) {
    }

    public record UpdateStatusRequest(@NotBlank @Pattern(regexp = "ACTIVE|DISABLED") String status) {
    }

    // ---- Issued CIDs (admin) ----

    public record IssueCidsRequest(@NotEmpty @Size(max = 1000) List<@Pattern(regexp = Patterns.CID) String> cids) {
    }

    public record IssueCidsResult(int issued, List<String> skipped) {
    }

    public record IssuedCidView(String cid, String status, Instant issuedAt, Instant registeredAt, Long userId) {
        public static IssuedCidView of(IssuedCid c) {
            return new IssuedCidView(c.getCid(), c.getStatus().name(), c.getIssuedAt(), c.getRegisteredAt(), c.getUserId());
        }
    }
}

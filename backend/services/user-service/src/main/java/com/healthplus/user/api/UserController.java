package com.healthplus.user.api;

import com.healthplus.common.api.ApiResponse;
import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.common.web.Headers;
import com.healthplus.user.api.UserDtos.AdminUpdateUserRequest;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.api.UserDtos.IssueCidsRequest;
import com.healthplus.user.api.UserDtos.IssueCidsResult;
import com.healthplus.user.api.UserDtos.IssuedCidView;
import com.healthplus.user.api.UserDtos.CidStatusRequest;
import com.healthplus.user.api.UserDtos.UpdateStatusRequest;
import com.healthplus.user.api.UserDtos.UpdateUserRequest;
import com.healthplus.user.api.UserDtos.UserView;
import com.healthplus.user.domain.IssuedCid;
import com.healthplus.user.domain.UserProfile;
import com.healthplus.user.service.IssuedCidService;
import com.healthplus.user.service.UserService;
import javax.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;

@RestController
public class UserController {

    private final UserService users;
    private final IssuedCidService cids;

    public UserController(UserService users, IssuedCidService cids) {
        this.users = users;
        this.cids = cids;
    }

    // ---- Internal (service-to-service via OpenFeign; not routed by the gateway) ----

    @PostMapping("/internal/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserView createInternal(@Valid @RequestBody CreateUserRequest request) {
        return users.create(request);
    }

    @GetMapping("/internal/users/{id}")
    public UserView getInternal(@PathVariable long id) {
        return users.get(id);
    }

    @GetMapping("/internal/user-stats")
    public UserDtos.UserStatsView statsInternal(@RequestParam java.time.Instant from, @RequestParam java.time.Instant to) {
        return users.stats(from, to);
    }

    // ---- End user ----

    @GetMapping("/api/users/me")
    public ApiResponse<UserView> me(@RequestHeader(Headers.USER_ID) long userId) {
        return ApiResponse.ok(users.get(userId));
    }

    @PatchMapping("/api/users/me")
    public ApiResponse<UserView> updateMe(@RequestHeader(Headers.USER_ID) long userId,
                                          @Valid @RequestBody UpdateUserRequest request) {
        return ApiResponse.ok(users.update(userId, request));
    }

    // ---- Admin (gateway already requires ADMIN/OPERATOR; checked again here) ----

    @GetMapping("/api/admin/users")
    public ApiResponse<PageResult<UserView>> list(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                                  @RequestParam(required = false) String q,
                                                  @RequestParam(required = false) UserProfile.Status status,
                                                  @RequestParam(required = false) java.util.List<Long> ids,
                                                  @RequestParam(required = false) java.util.List<String> netIds,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        requireRole(roles, "ADMIN", "OPERATOR");
        if ((ids != null && ids.size() > 500) || (netIds != null && netIds.size() > 500)) {
            throw ApiException.badRequest("VALIDATION_FAILED", "At most 500 ids / netIds");
        }
        return ApiResponse.ok(users.search(q, status, ids, netIds, page, size));
    }

    @PatchMapping("/api/admin/users/{id}")
    public ApiResponse<UserView> adminUpdate(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                             @RequestHeader(value = Headers.USER_ID, defaultValue = "") String adminId,
                                             @PathVariable long id,
                                             @Valid @RequestBody AdminUpdateUserRequest request) {
        requireRole(roles, "ADMIN");
        return ApiResponse.ok(users.adminUpdate(id, request, adminId));
    }

    @GetMapping("/api/admin/users/{id}")
    public ApiResponse<UserView> get(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                     @PathVariable long id) {
        requireRole(roles, "ADMIN", "OPERATOR");
        return ApiResponse.ok(users.get(id));
    }

    @PutMapping("/api/admin/users/{id}/status")
    public ApiResponse<UserView> setStatus(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                           @PathVariable long id,
                                           @Valid @RequestBody UpdateStatusRequest request) {
        requireRole(roles, "ADMIN");
        return ApiResponse.ok(users.updateStatus(id, UserProfile.Status.valueOf(request.status())));
    }

    @PostMapping("/api/admin/cids")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<IssueCidsResult> issueCids(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                                  @Valid @RequestBody IssueCidsRequest request) {
        requireRole(roles, "ADMIN");
        return ApiResponse.ok(cids.issue(request.cids()));
    }

    @GetMapping("/api/admin/cids")
    public ApiResponse<PageResult<IssuedCidView>> listCids(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                                           @RequestParam(required = false) String q,
                                                           @RequestParam(required = false) IssuedCid.Status status,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        requireRole(roles, "ADMIN", "OPERATOR");
        return ApiResponse.ok(cids.search(q, status, page, size));
    }

    @PutMapping("/api/admin/cids/{cid}/status")
    public ApiResponse<IssuedCidView> setCidStatus(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                                   @PathVariable String cid,
                                                   @Valid @RequestBody CidStatusRequest request) {
        requireRole(roles, "ADMIN");
        return ApiResponse.ok(cids.setStatus(cid, IssuedCid.Status.valueOf(request.status())));
    }

    private static void requireRole(String rolesHeader, String... allowed) {
        var granted = Arrays.asList(rolesHeader.split(","));
        if (Arrays.stream(allowed).noneMatch(granted::contains)) {
            throw ApiException.forbidden();
        }
    }
}

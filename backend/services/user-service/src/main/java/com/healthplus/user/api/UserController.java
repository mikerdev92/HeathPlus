package com.healthplus.user.api;

import com.healthplus.common.api.ApiResponse;
import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.common.web.Headers;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.api.UserDtos.UpdateStatusRequest;
import com.healthplus.user.api.UserDtos.UpdateUserRequest;
import com.healthplus.user.api.UserDtos.UserView;
import com.healthplus.user.domain.UserProfile;
import com.healthplus.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;

@RestController
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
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
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        requireRole(roles, "ADMIN", "OPERATOR");
        return ApiResponse.ok(users.search(q, page, size));
    }

    @GetMapping("/api/admin/users/{id}")
    public ApiResponse<UserView> get(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                     @PathVariable long id) {
        requireRole(roles, "ADMIN", "OPERATOR");
        return ApiResponse.ok(users.get(id));
    }

    @PatchMapping("/api/admin/users/{id}/status")
    public ApiResponse<UserView> setStatus(@RequestHeader(value = Headers.USER_ROLES, defaultValue = "") String roles,
                                           @PathVariable long id,
                                           @Valid @RequestBody UpdateStatusRequest request) {
        requireRole(roles, "ADMIN");
        return ApiResponse.ok(users.updateStatus(id, UserProfile.Status.valueOf(request.status())));
    }

    private static void requireRole(String rolesHeader, String... allowed) {
        var granted = Arrays.asList(rolesHeader.split(","));
        if (Arrays.stream(allowed).noneMatch(granted::contains)) {
            throw ApiException.forbidden();
        }
    }
}

package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.application.service.ApiKeyServiceApplication;
import com.fairylandfuture.gateway.application.service.UserServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.user.*;
import com.fairylandfuture.gateway.interfaces.web.shared.CallerAttribute;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 只有管理员可以访问,由 AccessInterceptor 保证。
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
class UserController {

    private final UserServiceApplication users;
    private final ApiKeyServiceApplication keys;

    @GetMapping
    Response<List<UserResponse>> list() {
        return Response.success(users.list().stream().map(UserResponse::of).toList());
    }

    @GetMapping("/{userId}")
    Response<UserResponse> get(@PathVariable long userId) {
        return Response.success(UserResponse.of(users.get(userId)));
    }

    /**
     * 新用户没有密钥,需要再调用 {@link #createKey} 为他创建。
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        return Response.created(UserResponse.of(users.create(request.getName(), request.getRole())));
    }

    @PutMapping("/{userId}")
    Response<UserResponse> update(@PathVariable long userId, @Valid @RequestBody UpdateUserRequest request) {
        return Response.success(UserResponse.of(users.update(userId, request.getRole(), request.getEnabled())));
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long userId) {
        users.delete(userId);
    }

    @GetMapping("/{userId}/api-keys")
    Response<List<ApiKeyResponse>> listKeys(@PathVariable long userId) {
        users.get(userId);
        return Response.success(keys.list(userId).stream().map(ApiKeyResponse::of).toList());
    }

    @PostMapping("/{userId}/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    Response<CreatedApiKeyResponse> createKey(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller,
                                              @PathVariable long userId,
                                              @Valid @RequestBody ApiKeyRequest request) {
        users.get(userId);
        return Response.created(CreatedApiKeyResponse.of(
                keys.create(caller, userId, request.getName(), request.getExpiresAt())));
    }
}

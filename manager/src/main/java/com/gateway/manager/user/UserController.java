package com.gateway.manager.user;

import com.gateway.manager.audit.Audit;
import com.gateway.manager.web.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 只有管理员可以访问,由 AccessInterceptor 保证。 */
@RestController
@RequestMapping("/api/v1/users")
class UserController {

    record CreateRequest(
            @NotNull @Pattern(regexp = "[a-z0-9][a-z0-9._-]{0,62}", message = "只能包含小写字母、数字和 . _ -,最长 63 个字符")
            String name,
            @NotNull Role role) {
    }

    record UpdateRequest(@NotNull Role role, @NotNull Boolean enabled) {
    }

    private final UserRepository users;
    private final ApiKeyRepository keys;
    private final ApiKeyService keyService;

    UserController(UserRepository users, ApiKeyRepository keys, ApiKeyService keyService) {
        this.users = users;
        this.keys = keys;
        this.keyService = keyService;
    }

    @GetMapping
    List<User> list() {
        return users.findAll();
    }

    @GetMapping("/{userId}")
    User get(@PathVariable long userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("用户不存在:" + userId));
    }

    /** 新用户没有密钥,需要再调用 {@link #createKey} 为他创建。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    User create(@Valid @RequestBody CreateRequest request) {
        if (users.findByName(request.name()).isPresent()) {
            throw ApiException.conflict("用户名已存在:" + request.name());
        }
        Audit.note("用户 " + request.name() + "," + request.role());
        return get(users.insert(request.name(), request.role()));
    }

    /** 停用后,该用户的所有密钥立即失效,站点继续运行。 */
    @PutMapping("/{userId}")
    User update(@PathVariable long userId, @Valid @RequestBody UpdateRequest request) {
        User user = get(userId);
        if (userId == User.BUILT_IN_ID && (request.role() != Role.ADMIN || !request.enabled())) {
            throw ApiException.conflict("内置管理员不能停用或降级");
        }
        users.update(userId, request.role(), request.enabled());
        Audit.note("用户 " + user.name() + "," + request.role() + (request.enabled() ? "" : ",已停用"));
        return get(userId);
    }

    /** 名下还有站点时不能删除,需要先转交或删除站点。 */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long userId) {
        User user = get(userId);
        if (userId == User.BUILT_IN_ID) {
            throw ApiException.conflict("内置管理员不能删除");
        }
        Audit.note("用户 " + user.name());
        try {
            users.delete(userId);
        } catch (DataIntegrityViolationException e) { // 外键保证,不会和新建站点冲突
            throw ApiException.conflict("用户名下还有站点,请先转交或删除:" + user.name());
        }
    }

    @GetMapping("/{userId}/api-keys")
    List<ApiKey> listKeys(@PathVariable long userId) {
        get(userId);
        return keys.findAll(userId);
    }

    @PostMapping("/{userId}/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    ApiKeyService.Created createKey(@RequestAttribute(Caller.ATTRIBUTE) Caller caller, @PathVariable long userId,
                                    @Valid @RequestBody ApiKeyController.Request request) {
        get(userId);
        return keyService.create(caller, userId, request.name(), request.expiresAt());
    }
}

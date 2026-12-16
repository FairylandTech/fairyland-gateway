package com.gateway.manager.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 管理自己的 API Key。管理员可以删除任何人的。 */
@RestController
class ApiKeyController {

    /** expiresAt 不传时不过期。 */
    record Request(@NotBlank @Size(max = 100) String name, Instant expiresAt) {
    }

    record Me(long id, String name, Role role) {
    }

    private final ApiKeyService service;
    private final ApiKeyRepository keys;

    ApiKeyController(ApiKeyService service, ApiKeyRepository keys) {
        this.service = service;
        this.keys = keys;
    }

    @GetMapping("/api/v1/me")
    Me me(@RequestAttribute(Caller.ATTRIBUTE) Caller caller) {
        return new Me(caller.userId(), caller.name(), caller.role());
    }

    @GetMapping("/api/v1/api-keys")
    List<ApiKey> list(@RequestAttribute(Caller.ATTRIBUTE) Caller caller) {
        return keys.findAll(caller.userId());
    }

    @PostMapping("/api/v1/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    ApiKeyService.Created create(@RequestAttribute(Caller.ATTRIBUTE) Caller caller, @Valid @RequestBody Request request) {
        return service.create(caller, caller.userId(), request.name(), request.expiresAt());
    }

    @DeleteMapping("/api/v1/api-keys/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(Caller.ATTRIBUTE) Caller caller, @PathVariable long keyId) {
        service.delete(caller, keyId);
    }
}

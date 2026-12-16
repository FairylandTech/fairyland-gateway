package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.application.service.SiteServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.site.SiteRequest;
import com.fairylandfuture.gateway.interfaces.rest.payload.site.SiteResponse;
import com.fairylandfuture.gateway.interfaces.web.shared.CallerAttribute;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/sites")
@RequiredArgsConstructor
class SiteController {

    private final SiteServiceApplication service;

    @GetMapping
    Response<List<SiteResponse>> list(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller) {
        return Response.success(service.list(caller).stream().map(SiteResponse::of).toList());
    }

    @GetMapping("/{siteId}")
    Response<SiteResponse> get(@PathVariable long siteId) {
        return Response.success(SiteResponse.of(service.get(siteId)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response<SiteResponse> create(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller,
                                  @Valid @RequestBody SiteRequest request) {
        return Response.created(SiteResponse.of(service.create(caller, request.toCommand())));
    }

    @PutMapping("/{siteId}")
    Response<SiteResponse> update(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller, @PathVariable long siteId,
                                  @Valid @RequestBody SiteRequest request) {
        return Response.success(SiteResponse.of(service.update(caller, siteId, request.toCommand())));
    }

    @DeleteMapping("/{siteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long siteId) {
        service.delete(siteId);
    }
}

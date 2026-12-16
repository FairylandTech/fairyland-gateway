package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.UpstreamServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.upstream.UpstreamRequest;
import com.fairylandfuture.gateway.interfaces.rest.payload.upstream.UpstreamResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/upstreams")
@RequiredArgsConstructor
class UpstreamController {

    private final UpstreamServiceApplication service;

    @GetMapping
    Response<List<UpstreamResponse>> list() {
        return Response.success(service.list().stream().map(UpstreamResponse::of).toList());
    }

    @GetMapping("/{id}")
    Response<UpstreamResponse> get(@PathVariable long id) {
        return Response.success(UpstreamResponse.of(service.get(id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response<UpstreamResponse> create(@Valid @RequestBody UpstreamRequest request) {
        return Response.created(UpstreamResponse.of(service.create(request.getName(), request.getTargets())));
    }

    @PutMapping("/{id}")
    Response<UpstreamResponse> update(@PathVariable long id, @Valid @RequestBody UpstreamRequest request) {
        return Response.success(UpstreamResponse.of(service.update(id, request.getName(), request.getTargets())));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}

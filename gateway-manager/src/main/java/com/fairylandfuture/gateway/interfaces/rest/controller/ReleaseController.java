package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.ReleaseServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.release.ReleaseResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

@RestController
@RequestMapping("/api/v1/sites/{siteId}/releases")
@RequiredArgsConstructor
class ReleaseController {

    private final ReleaseServiceApplication service;

    @GetMapping
    Response<List<ReleaseResponse>> list(@PathVariable long siteId) {
        return Response.success(service.list(siteId).stream().map(ReleaseResponse::of).toList());
    }

    /**
     * 请求体就是 zip 文件本身,边接收边写入磁盘。
     */
    @PostMapping(consumes = "application/zip")
    @ResponseStatus(HttpStatus.CREATED)
    Response<ReleaseResponse> publish(@PathVariable long siteId, InputStream body) throws IOException {
        return Response.created(ReleaseResponse.of(service.publish(siteId, body)));
    }

    @PostMapping("/{number}/activate")
    Response<ReleaseResponse> activate(@PathVariable long siteId, @PathVariable int number) {
        return Response.success(ReleaseResponse.of(service.activate(siteId, number)));
    }
}

package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.ReleaseServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.release.ReleaseResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

@RestController
@RequestMapping("/api/v1/sites/{siteId}/releases")
@RequiredArgsConstructor
@Tag(name = "发布版本", description = "STATIC 规则使用的静态文件")
class ReleaseController {

    private final ReleaseServiceApplication service;

    @Operation(summary = "版本列表")
    @GetMapping
    Response<List<ReleaseResponse>> list(@PathVariable long siteId) {
        return Response.success(service.list(siteId).stream().map(ReleaseResponse::of).toList());
    }

    /**
     * 请求体就是 zip 文件本身,边接收边写入磁盘。
     */
    @RequestBody(required = true, content = @Content(
            mediaType = "application/zip", schema = @Schema(type = "string", format = "binary")))
    @Operation(summary = "上传 zip 并发布", description = "请求体是 zip 文件本身,index.html 要在 zip 的根目录。上传后立即生效。")
    @PostMapping(consumes = "application/zip")
    @ResponseStatus(HttpStatus.CREATED)
    Response<ReleaseResponse> publish(@PathVariable long siteId, InputStream body) throws IOException {
        return Response.created(ReleaseResponse.of(service.publish(siteId, body)));
    }

    @Operation(summary = "切换到指定版本", description = "用于回滚,立即生效。")
    @PostMapping("/{number}/activate")
    Response<ReleaseResponse> activate(@PathVariable long siteId, @PathVariable int number) {
        return Response.success(ReleaseResponse.of(service.activate(siteId, number)));
    }
}

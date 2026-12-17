package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.application.service.SiteServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.site.SiteRequest;
import com.fairylandfuture.gateway.interfaces.rest.payload.site.SiteResponse;
import com.fairylandfuture.gateway.interfaces.web.shared.CallerAttribute;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/sites")
@RequiredArgsConstructor
@Tag(name = "站点", description = "绑定域名和转发规则。普通用户只能管理自己的站点")
class SiteController {

    private final SiteServiceApplication service;

    @Operation(summary = "站点列表", description = "管理员看到全部站点,普通用户只看到自己的。")
    @GetMapping
    Response<List<SiteResponse>> list(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller) {
        return Response.success(service.list(caller).stream().map(SiteResponse::of).toList());
    }

    @Operation(summary = "查看站点")
    @GetMapping("/{siteId}")
    Response<SiteResponse> get(@PathVariable long siteId) {
        return Response.success(SiteResponse.of(service.get(siteId)));
    }

    @Operation(summary = "新建站点", description = "保存后立即在 Kong 生效。后端要先登记。")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response<SiteResponse> create(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller,
                                  @Valid @RequestBody SiteRequest request) {
        return Response.created(SiteResponse.of(service.create(caller, request.toCommand())));
    }

    @Operation(summary = "修改站点", description = "要提交全部内容,没有传的黑白名单、限流和鉴权设置会被取消。")
    @PutMapping("/{siteId}")
    Response<SiteResponse> update(@RequestAttribute(CallerAttribute.NAME) CurrentUser caller, @PathVariable long siteId,
                                  @Valid @RequestBody SiteRequest request) {
        return Response.success(SiteResponse.of(service.update(caller, siteId, request.toCommand())));
    }

    @Operation(summary = "删除站点", description = "域名立即停止访问,证书、访问密钥和已发布的文件一起删除,不能恢复。")
    @DeleteMapping("/{siteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long siteId) {
        service.delete(siteId);
    }
}

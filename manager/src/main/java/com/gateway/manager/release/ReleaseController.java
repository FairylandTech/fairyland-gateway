package com.gateway.manager.release;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sites/{siteId}/releases")
class ReleaseController {

    private final ReleaseService service;

    ReleaseController(ReleaseService service) {
        this.service = service;
    }

    @GetMapping
    List<Release> list(@PathVariable long siteId) {
        return service.list(siteId);
    }

    /** 请求体就是 zip 文件本身,边接收边写入磁盘。 */
    @PostMapping(consumes = "application/zip")
    @ResponseStatus(HttpStatus.CREATED)
    Release publish(@PathVariable long siteId, InputStream body) throws IOException {
        return service.publish(siteId, body);
    }

    @PostMapping("/{number}/activate")
    Release activate(@PathVariable long siteId, @PathVariable int number) {
        return service.activate(siteId, number);
    }
}

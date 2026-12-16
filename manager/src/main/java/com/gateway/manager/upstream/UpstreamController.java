package com.gateway.manager.upstream;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/upstreams")
class UpstreamController {

    record Request(
            @NotNull @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,62}", message = "只能包含小写字母、数字和连字符,最长 63 个字符")
            String name,
            @NotEmpty @Size(max = 32) List<String> targets) {
    }

    record Response(long id, String name, List<String> targets) {

        static Response of(Upstream upstream) {
            return new Response(upstream.id(), upstream.name(),
                    upstream.targets().stream().map(Target::toString).toList());
        }
    }

    private final UpstreamService service;
    private final UpstreamRepository upstreams;

    UpstreamController(UpstreamService service, UpstreamRepository upstreams) {
        this.service = service;
        this.upstreams = upstreams;
    }

    @GetMapping
    List<Response> list() {
        return upstreams.findAll().stream().map(Response::of).toList();
    }

    @GetMapping("/{id}")
    Response get(@PathVariable long id) {
        return Response.of(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response create(@Valid @RequestBody Request request) {
        return Response.of(service.create(request.name(), request.targets()));
    }

    @PutMapping("/{id}")
    Response update(@PathVariable long id, @Valid @RequestBody Request request) {
        return Response.of(service.update(id, request.name(), request.targets()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}

package com.fairylandfuture.gateway.interfaces.rest.payload.upstream;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 登记或修改后端。
 */
@Getter
@Setter
public class UpstreamRequest {

    @NotNull
    @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,62}", message = "只能包含小写字母、数字和连字符,最长 63 个字符")
    private String name;
    @NotEmpty
    @Size(max = 32)
    private List<String> targets;
}

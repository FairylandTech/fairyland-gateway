package com.fairylandfuture.gateway.interfaces.rest.payload.upstream;

import com.fairylandfuture.gateway.application.contract.result.UpstreamResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * 后端。
 */
@Getter
@AllArgsConstructor
public class UpstreamResponse {

    private final long id;
    private final String name;
    private final List<String> targets;

    public static UpstreamResponse of(UpstreamResult upstream) {
        return new UpstreamResponse(upstream.getId(), upstream.getName(), upstream.getTargets());
    }
}

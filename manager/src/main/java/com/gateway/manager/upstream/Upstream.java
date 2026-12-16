package com.gateway.manager.upstream;

import java.util.List;

public record Upstream(long id, String name, List<Target> targets) {
}

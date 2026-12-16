package com.gateway.manager.upstream;

import com.gateway.manager.audit.Audit;
import com.gateway.manager.kong.ConfigPublisher;
import com.gateway.manager.web.ApiException;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class UpstreamService {

    private static final long NEW = 0;

    private final UpstreamRepository upstreams;
    private final TargetPolicy policy;
    private final ConfigPublisher publisher;

    UpstreamService(UpstreamRepository upstreams, TargetPolicy policy, ConfigPublisher publisher) {
        this.upstreams = upstreams;
        this.policy = policy;
        this.publisher = publisher;
    }

    Upstream get(long id) {
        return upstreams.findById(id).orElseThrow(() -> ApiException.notFound("后端不存在:" + id));
    }

    Upstream create(String name, List<String> targets) {
        List<Target> parsed = parse(targets);
        return publisher.change(() -> {
            checkName(name, NEW);
            note(name, parsed);
            return get(upstreams.insert(name, parsed));
        });
    }

    Upstream update(long id, String name, List<String> targets) {
        List<Target> parsed = parse(targets);
        return publisher.change(() -> {
            get(id);
            checkName(name, id);
            note(name, parsed);
            upstreams.update(id, name, parsed);
            return get(id);
        });
    }

    void delete(long id) {
        publisher.change(() -> {
            Upstream upstream = get(id);
            note(upstream.name(), upstream.targets());
            List<String> sites = upstreams.sitesUsing(id);
            if (!sites.isEmpty()) {
                throw ApiException.conflict("后端正在被站点使用:" + String.join("、", sites));
            }
            upstreams.delete(id);
            return null;
        });
    }

    private static void note(String name, List<Target> targets) {
        Audit.note("后端 " + name + targets);
    }

    private List<Target> parse(List<String> targets) {
        List<Target> parsed = targets.stream().map(Target::parse).toList();
        parsed.forEach(policy::check);
        if (parsed.stream().distinct().count() != parsed.size()) {
            throw ApiException.invalid("后端地址重复");
        }
        return parsed;
    }

    private void checkName(String name, long exceptId) {
        if (upstreams.nameTaken(name, exceptId)) {
            throw ApiException.conflict("后端名称已存在:" + name);
        }
    }
}

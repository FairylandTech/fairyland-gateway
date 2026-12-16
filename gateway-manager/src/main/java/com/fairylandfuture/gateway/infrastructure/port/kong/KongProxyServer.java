package com.fairylandfuture.gateway.infrastructure.port.kong;

import com.fairylandfuture.gateway.common.support.Hashes;
import com.fairylandfuture.gateway.domain.model.proxy.valueobject.ProxyConfiguration;
import com.fairylandfuture.gateway.domain.port.ProxyServer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
class KongProxyServer implements ProxyServer {

    private final KongConfigRenderer renderer;
    private final KongClient kong;
    private final KongConfigFile file;

    @Override
    public void apply(ProxyConfiguration configuration) {
        String yaml = renderer.render(configuration);
        kong.load(yaml);
        file.write(yaml);
    }

    @Override
    public void reconcile(ProxyConfiguration configuration) {
        String yaml = renderer.render(configuration);
        if (!Hashes.md5Hex(yaml).equals(kong.currentHash())) {
            kong.load(yaml);
            log.info("Kong 的配置与数据库不一致,已重新下发");
        }
        if (!file.contains(yaml)) {
            file.write(yaml);
            log.info("kong.yml 与数据库不一致,已重新写入");
        }
    }

    @Override
    public boolean isInSync(ProxyConfiguration configuration) {
        return Hashes.md5Hex(renderer.render(configuration)).equals(kong.currentHash());
    }
}

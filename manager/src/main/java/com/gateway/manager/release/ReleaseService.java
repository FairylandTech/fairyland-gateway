package com.gateway.manager.release;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.audit.Audit;
import com.gateway.manager.release.ReleaseFiles.Staged;
import com.gateway.manager.release.ReleaseRepository.Current;
import com.gateway.manager.site.Site;
import com.gateway.manager.site.SiteRepository;
import com.gateway.manager.web.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 发布静态文件。只切换文件,不需要修改 Kong 配置。 */
@Service
class ReleaseService {

    private static final Logger log = LoggerFactory.getLogger(ReleaseService.class);

    private final TransactionTemplate transaction;
    private final ReleaseRepository releases;
    private final SiteRepository sites;
    private final ReleaseFiles files;
    private final int keep;

    ReleaseService(TransactionTemplate transaction, ReleaseRepository releases, SiteRepository sites,
                   ReleaseFiles files, GatewayProperties properties) {
        this.transaction = transaction;
        this.releases = releases;
        this.sites = sites;
        this.files = files;
        this.keep = properties.release().keep();
    }

    List<Release> list(long siteId) {
        site(siteId);
        return releases.findAll(siteId);
    }

    /** 上传并立即生效。 */
    Release publish(long siteId, InputStream upload) throws IOException {
        if (!site(siteId).hasStaticRule()) {
            throw ApiException.conflict("站点没有 STATIC 规则,发布后也无法访问。请先添加规则");
        }
        // 上传和解压可能很慢,放在事务外面
        try (Staged staged = files.stage(upload)) {
            Release published = switchRelease(siteId, () -> {
                int number = releases.findAll(siteId).stream().mapToInt(Release::number).max().orElse(0) + 1;
                files.install(staged, siteId, number);
                releases.insert(siteId, number, staged.size(), staged.fileCount(), staged.sha256());
                return number;
            });
            log.info("站点 {} 已发布版本 {},共 {} 个文件", siteId, published.number(), published.fileCount());
            prune(siteId);
            return published;
        }
    }

    /** 切换到已有的版本,用于回滚。 */
    Release activate(long siteId, int number) {
        return switchRelease(siteId, () -> {
            if (releases.findAll(siteId).stream().noneMatch(release -> release.number() == number)) {
                throw ApiException.notFound("版本不存在:" + number);
            }
            return number;
        });
    }

    private interface NumberSupplier {
        int get();
    }

    /** 在事务里确定版本号并切换,返回切换后的当前版本。 */
    private Release switchRelease(long siteId, NumberSupplier supplier) {
        try {
            return transaction.execute(status -> {
                if (!releases.lockSite(siteId)) {
                    throw siteNotFound(siteId);
                }
                int number = supplier.get();
                releases.setCurrent(siteId, number);
                Audit.note("版本 " + number);
                Release current = releases.findAll(siteId).stream()
                        .filter(Release::current).findFirst().orElseThrow();
                files.activate(siteId, number); // 放在最后:前面的步骤失败时,对外的版本不变
                return current;
            });
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            restore(siteId); // 提交事务失败时,链接可能已经切换
            throw e;
        }
    }

    private void prune(long siteId) {
        // 加锁后重新查询:刚才可能有人切换到了某个旧版本
        List<Release> old = transaction.execute(status -> {
            releases.lockSite(siteId);
            List<Release> removable = releases.findAll(siteId).stream()
                    .skip(keep).filter(release -> !release.current()).toList();
            removable.forEach(release -> releases.delete(siteId, release.number()));
            return removable;
        });
        old.forEach(release -> files.deleteRelease(siteId, release.number()));
    }

    /** 启动时按数据库修复链接,处理切换途中断电或从备份恢复的情况。 */
    @EventListener(ApplicationReadyEvent.class)
    void restoreAll() {
        releases.findAllCurrent().stream().map(Current::siteId).forEach(this::restore);
    }

    private void restore(long siteId) {
        try {
            transaction.executeWithoutResult(status -> {
                if (releases.lockSite(siteId)) {
                    releases.findCurrent(siteId).ifPresentOrElse(
                            number -> files.activate(siteId, number), () -> files.deactivate(siteId));
                }
            });
        } catch (RuntimeException e) {
            log.error("站点 {} 的文件与数据库不一致", siteId, e);
        }
    }

    private Site site(long siteId) {
        return sites.findById(siteId).orElseThrow(() -> siteNotFound(siteId));
    }

    private static ApiException siteNotFound(long siteId) {
        return ApiException.notFound("站点不存在:" + siteId);
    }
}

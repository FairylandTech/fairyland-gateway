package com.gateway.manager.release;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.web.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.springframework.util.unit.DataSize;

/**
 * 站点目录的读写:
 * <pre>
 * sites/12/releases/7/        一个版本的文件
 * sites/12/current            指向 releases/7 的链接,static 容器从这里读取
 * sites/.tmp/                 上传和解压中的文件
 * </pre>
 */
@Component
public class ReleaseFiles {

    /** 已解压、等待发布的文件。用完必须关闭,没有发布的会被删除。 */
    record Staged(Path workDir, Path content, long size, int fileCount, String sha256) implements AutoCloseable {

        @Override
        public void close() {
            deleteQuietly(workDir);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(ReleaseFiles.class);

    private final Path root;
    private final Path temp;
    private final DataSize maxUpload;
    private final ReleaseArchive archive;

    ReleaseFiles(GatewayProperties properties) {
        this.root = properties.sitesDir().toAbsolutePath().normalize();
        this.temp = root.resolve(".tmp");
        this.maxUpload = properties.release().maxUpload();
        this.archive = new ReleaseArchive(properties.release());
        try {
            FileSystemUtils.deleteRecursively(temp); // 上次异常退出时留下的文件
            Files.createDirectories(temp);
        } catch (IOException e) {
            throw new UncheckedIOException("无法写入站点目录 " + root, e);
        }
    }

    Staged stage(InputStream upload) throws IOException {
        Path workDir = Files.createTempDirectory(temp, "upload");
        try {
            Path zip = workDir.resolve("upload.zip");
            String sha256 = save(upload, zip);
            Path content = Files.createDirectory(workDir.resolve("content"));
            ReleaseArchive.Content extracted = archive.extract(zip, content);
            Files.delete(zip);
            makeReadable(content);
            return new Staged(workDir, content, extracted.size(), extracted.fileCount(), sha256);
        } catch (IOException | RuntimeException e) {
            deleteQuietly(workDir);
            throw e;
        }
    }

    /** 放到正式位置,但还不对外生效。 */
    void install(Staged staged, long siteId, int number) {
        Path release = release(siteId, number);
        try {
            // 数据库里没有这个版本,已有的目录只可能是上次没有完成的发布
            FileSystemUtils.deleteRecursively(release);
            Files.createDirectories(release.getParent());
            Files.move(staged.content(), release, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("写入 " + release + " 失败", e);
        }
    }

    /** 让指定版本对外生效。替换链接是原子操作,访客不会看到中间状态。 */
    void activate(long siteId, int number) {
        Path current = site(siteId).resolve("current");
        Path target = Path.of("releases", String.valueOf(number));
        try {
            if (!Files.isDirectory(release(siteId, number))) {
                throw new IOException("版本目录不存在:" + release(siteId, number));
            }
            if (Files.isSymbolicLink(current) && Files.readSymbolicLink(current).equals(target)) {
                return;
            }
            Path next = site(siteId).resolve("current.next");
            Files.deleteIfExists(next);
            Files.createSymbolicLink(next, target);
            Files.move(next, current, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("切换站点 " + siteId + " 的版本失败", e);
        }
    }

    /** 让站点回到没有发布过的状态。 */
    void deactivate(long siteId) {
        try {
            Files.deleteIfExists(site(siteId).resolve("current"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void deleteRelease(long siteId, int number) {
        deleteQuietly(release(siteId, number));
    }

    public void deleteSite(long siteId) {
        deleteQuietly(site(siteId));
    }

    private Path site(long siteId) {
        return root.resolve(String.valueOf(siteId));
    }

    private Path release(long siteId, int number) {
        return site(siteId).resolve("releases").resolve(String.valueOf(number));
    }

    private String save(InputStream upload, Path zip) throws IOException {
        MessageDigest digest = sha256();
        long size = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = new DigestInputStream(upload, digest); OutputStream out = Files.newOutputStream(zip)) {
            int read;
            while ((read = in.read(buffer)) > 0) {
                size += read;
                if (size > maxUpload.toBytes()) {
                    throw ApiException.tooLarge("zip 超过 " + maxUpload.toMegabytes() + " MB");
                }
                out.write(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** static 容器用另一个用户运行,需要所有用户可读。 */
    private static void makeReadable(Path content) throws IOException {
        try (Stream<Path> paths = Files.walk(content)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                boolean directory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(directory ? "rwxr-xr-x" : "rw-r--r--"));
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            FileSystemUtils.deleteRecursively(path);
        } catch (IOException e) {
            log.warn("删除 {} 失败,只占用磁盘空间,不影响访问", path, e);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

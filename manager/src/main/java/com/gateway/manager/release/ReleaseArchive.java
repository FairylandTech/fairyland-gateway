package com.gateway.manager.release;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.web.ApiException;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.zip.ZipException;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

/** 检查并解压上传的 zip。压缩包来自外部,其中的文件名和大小都不可信。 */
final class ReleaseArchive {

    record Content(long size, int fileCount) {
    }

    private static final String INDEX = "index.html";

    private final GatewayProperties.Release limits;

    ReleaseArchive(GatewayProperties.Release limits) {
        this.limits = limits;
    }

    /** target 必须是已存在的空目录。 */
    Content extract(Path zip, Path target) throws IOException {
        long size = 0;
        int count = 0;
        try (ZipFile file = ZipFile.builder().setPath(zip).get()) {
            checkIndex(file);
            Enumeration<ZipArchiveEntry> entries = file.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                if (isMacMetadata(entry.getName())) {
                    continue;
                }
                Path path = resolve(target, entry);
                if (entry.isDirectory()) {
                    Files.createDirectories(path);
                    continue;
                }
                if (++count > limits.maxFiles()) {
                    throw ApiException.invalid("文件数量超过 " + limits.maxFiles());
                }
                if (!file.canReadEntryData(entry)) {
                    throw ApiException.invalid("不支持加密或该压缩方式的文件:" + entry.getName());
                }
                Files.createDirectories(path.getParent());
                size += copy(file, entry, path, limits.maxExtracted().toBytes() - size);
            }
        } catch (ZipException | EOFException e) {
            throw ApiException.invalid("zip 文件已损坏或格式不正确");
        } catch (FileAlreadyExistsException e) {
            throw ApiException.invalid("zip 中有重复的路径:" + target.relativize(Path.of(e.getFile())));
        }
        return new Content(size, count);
    }

    private long copy(ZipFile file, ZipArchiveEntry entry, Path path, long remaining) throws IOException {
        long copied = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = file.getInputStream(entry);
             OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            int read;
            while ((read = in.read(buffer)) > 0) {
                copied += read;
                if (copied > remaining) { // 按实际写入量计算,不相信 zip 里声明的大小
                    throw ApiException.invalid("解压后超过 " + limits.maxExtracted().toMegabytes() + " MB");
                }
                out.write(buffer, 0, read);
            }
        }
        return copied;
    }

    private static Path resolve(Path target, ZipArchiveEntry entry) {
        String name = entry.getName();
        if (entry.isUnixSymlink()) {
            throw ApiException.invalid("zip 中不能包含符号链接:" + name);
        }
        String path = entry.isDirectory() ? name.substring(0, name.length() - 1) : name;
        boolean safe = !path.isEmpty() && path.chars().noneMatch(c -> c == '\\' || Character.isISOControl(c))
                && Arrays.stream(path.split("/", -1))
                .noneMatch(part -> part.isEmpty() || part.equals(".") || part.equals("..")
                        || part.getBytes(StandardCharsets.UTF_8).length > 255);
        Path resolved = safe ? target.resolve(path).normalize() : null;
        if (resolved == null || !resolved.startsWith(target) || resolved.equals(target)) {
            throw ApiException.invalid("zip 中有不允许的路径:" + name);
        }
        return resolved;
    }

    private static void checkIndex(ZipFile file) {
        ZipArchiveEntry index = file.getEntry(INDEX);
        if (index != null && !index.isDirectory()) {
            return;
        }
        // 常见错误:压缩了 dist 目录本身,而不是它里面的内容
        Enumeration<ZipArchiveEntry> entries = file.getEntries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name.endsWith("/" + INDEX) && name.indexOf('/') == name.length() - INDEX.length() - 1) {
                throw ApiException.invalid("index.html 应在 zip 的根目录,现在位于 " + name
                        + "。请进入该目录后再压缩其中的内容");
            }
        }
        throw ApiException.invalid("zip 的根目录没有 index.html");
    }

    /** macOS 的“压缩”功能会自动加入这些文件。 */
    private static boolean isMacMetadata(String name) {
        return name.startsWith("__MACOSX/") || name.equals(".DS_Store") || name.endsWith("/.DS_Store");
    }
}

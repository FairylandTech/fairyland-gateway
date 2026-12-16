package com.gateway.manager.release;

import java.time.Instant;

/** size 是解压后的总字节数,sha256 是上传的 zip 的校验值。 */
public record Release(int number, long size, int fileCount, String sha256, boolean current, Instant createdAt) {
}

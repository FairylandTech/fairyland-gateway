package com.fairylandfuture.gateway.domain.model.site.valueobject;

import com.fairylandfuture.gateway.common.exception.DomainException;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 每秒、每分钟、每小时最多的请求数。为 null 的不限制,至少有一个不为 null。
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class RateLimit {

    private final Integer second;
    private final Integer minute;
    private final Integer hour;

    public static RateLimit parse(Integer second, Integer minute, Integer hour) {
        List<Integer> limits = Stream.of(second, minute, hour).filter(Objects::nonNull).toList();
        if (limits.isEmpty()) {
            throw DomainException.invalid("限流至少要设置 second、minute、hour 中的一个");
        }
        if (limits.stream().anyMatch(limit -> limit < 1)) {
            throw DomainException.invalid("限流的次数必须大于 0");
        }
        // Kong 也有这个要求
        if (!limits.equals(limits.stream().sorted().toList())) {
            throw DomainException.invalid("较长时间的限流次数不能小于较短时间的");
        }
        return new RateLimit(second, minute, hour);
    }

    /**
     * 从数据库还原。全部为 null 表示没有设置限流,返回 null。
     */
    public static RateLimit restore(Integer second, Integer minute, Integer hour) {
        return second == null && minute == null && hour == null ? null : new RateLimit(second, minute, hour);
    }
}

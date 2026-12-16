package com.gateway.manager.upstream;

import com.gateway.manager.web.ApiException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 一个后端地址。host 是小写的主机名或 IPv4。 */
public record Target(String host, int port) {

    private static final Pattern FORMAT =
            Pattern.compile("([a-z0-9](?:[a-z0-9_.-]{0,251}[a-z0-9])?):([0-9]{1,5})");

    static Target parse(String value) {
        Matcher matcher = FORMAT.matcher(value == null ? "" : value.strip().toLowerCase());
        if (!matcher.matches() || matcher.group(1).contains("..")) {
            throw ApiException.invalid("后端地址格式应为“主机:端口”:" + value);
        }
        int port = Integer.parseInt(matcher.group(2));
        if (port < 1 || port > 65535) {
            throw ApiException.invalid("端口超出范围:" + value);
        }
        return new Target(matcher.group(1), port);
    }

    @Override
    public String toString() {
        return host + ":" + port;
    }
}

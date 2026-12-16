package com.gateway.manager.upstream;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.web.ApiException;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** 拒绝把网关自身、本机回环和云主机元数据等地址登记为后端。 */
@Component
class TargetPolicy {

    private static final Pattern IPV4 = Pattern.compile("(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?!$)|$)){4}");
    /** 最后一段是数字的主机名会被某些解析器当作 IP(如 127.1、0x7f000001),只接受标准写法。 */
    private static final Pattern NUMERIC_TAIL = Pattern.compile("(?:.*\\.)?(?:\\d+|0x[0-9a-f]*)");

    private final Set<String> reservedHosts;
    private final Cidr controlSubnet;

    TargetPolicy(GatewayProperties properties) {
        this.reservedHosts = properties.reservedHosts();
        this.controlSubnet = Cidr.parse(properties.controlSubnet());
    }

    void check(Target target) {
        String host = target.host();
        if (host.equals("localhost") || host.endsWith(".localhost") || reservedHosts.contains(host)) {
            throw ApiException.invalid("不能使用网关内部的地址:" + target);
        }
        if (IPV4.matcher(host).matches()) {
            int ip = Cidr.toInt(host);
            int first = ip >>> 24;
            boolean linkLocal = Cidr.parse("169.254.0.0/16").contains(ip);
            if (first == 0 || first == 127 || first >= 224 || linkLocal || controlSubnet.contains(ip)) {
                throw ApiException.invalid("不能使用该 IP 作为后端:" + target);
            }
        } else if (NUMERIC_TAIL.matcher(host).matches()) {
            throw ApiException.invalid("IP 地址格式不正确:" + target);
        }
    }

    private record Cidr(int network, int mask) {

        static Cidr parse(String value) {
            String[] parts = value.split("/");
            int bits = parts.length == 2 ? Integer.parseInt(parts[1]) : -1;
            if (bits < 1 || bits > 32 || !IPV4.matcher(parts[0]).matches()) {
                throw new IllegalArgumentException("网段格式不正确:" + value);
            }
            int mask = -1 << (32 - bits);
            return new Cidr(toInt(parts[0]) & mask, mask);
        }

        static int toInt(String ip) {
            int result = 0;
            for (String part : ip.split("\\.")) {
                result = result << 8 | Integer.parseInt(part);
            }
            return result;
        }

        boolean contains(int ip) {
            return (ip & mask) == network;
        }
    }
}

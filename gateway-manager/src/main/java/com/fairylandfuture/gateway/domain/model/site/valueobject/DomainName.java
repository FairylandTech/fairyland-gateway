package com.fairylandfuture.gateway.domain.model.site.valueobject;

import com.fairylandfuture.gateway.common.exception.DomainException;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;

import java.net.IDN;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 域名。统一为小写的 punycode。
 */
@Getter
@EqualsAndHashCode
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class DomainName {

    private static final Pattern NUMERIC_TAIL = Pattern.compile(".*\\.\\d+");

    private final String value;

    /**
     * 校验并规范化调用方输入的域名。
     */
    public static DomainName parse(String input) {
        String domain = input == null ? "" : input.strip();
        if (domain.startsWith("*")) {
            throw DomainException.invalid("暂不支持泛域名:" + input);
        }
        String ascii;
        try {
            ascii = IDN.toASCII(domain, IDN.USE_STD3_ASCII_RULES).toLowerCase();
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid("域名格式不正确:" + input);
        }
        if (!ascii.contains(".") || ascii.endsWith(".") || ascii.length() > 253
                || NUMERIC_TAIL.matcher(ascii).matches()) {
            throw DomainException.invalid("域名格式不正确:" + input);
        }
        return new DomainName(ascii);
    }

    /**
     * 解析一个站点的全部域名,不允许重复。
     */
    public static List<DomainName> parseAll(List<String> inputs) {
        List<DomainName> domains = inputs.stream().map(DomainName::parse).toList();
        if (domains.stream().distinct().count() != domains.size()) {
            throw DomainException.invalid("域名重复");
        }
        return domains;
    }

    /**
     * 由已经规范化的值还原,例如从数据库读取时。
     */
    public static DomainName restore(String value) {
        return new DomainName(value);
    }

    @Override
    public String toString() {
        return value;
    }
}

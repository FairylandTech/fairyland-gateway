package com.gateway.manager.site;

import com.gateway.manager.web.ApiException;
import java.net.IDN;
import java.util.regex.Pattern;

final class DomainNames {

    private static final Pattern NUMERIC_TAIL = Pattern.compile(".*\\.\\d+");

    private DomainNames() {
    }

    /** 校验域名并转为小写的 punycode。 */
    static String normalize(String value) {
        String domain = value == null ? "" : value.strip();
        if (domain.startsWith("*")) {
            throw ApiException.invalid("暂不支持泛域名:" + value);
        }
        String ascii;
        try {
            ascii = IDN.toASCII(domain, IDN.USE_STD3_ASCII_RULES).toLowerCase();
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid("域名格式不正确:" + value);
        }
        if (!ascii.contains(".") || ascii.endsWith(".") || ascii.length() > 253
                || NUMERIC_TAIL.matcher(ascii).matches()) {
            throw ApiException.invalid("域名格式不正确:" + value);
        }
        return ascii;
    }
}

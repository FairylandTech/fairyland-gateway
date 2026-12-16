package com.gateway.manager.site;

import com.gateway.manager.web.ApiException;
import java.util.regex.Pattern;

final class RulePaths {

    /** 只接受普通前缀。Kong 把 ~ 开头的值当作正则,正则的优先级会盖过证书验证路由。 */
    private static final Pattern FORMAT = Pattern.compile("/(?:[A-Za-z0-9._~-]+/)*[A-Za-z0-9._~-]*");
    private static final Pattern DOT_SEGMENT = Pattern.compile("(?:.*/)?\\.{1,2}(?:/.*)?");
    private static final String ACME_PATH = "/.well-known/acme-challenge";

    private RulePaths() {
    }

    static String check(String path) {
        if (path == null || path.length() > 200
                || !FORMAT.matcher(path).matches() || DOT_SEGMENT.matcher(path).matches()) {
            throw ApiException.invalid("路径应以 / 开头,只能包含字母、数字和 . _ ~ - /:" + path);
        }
        if (path.startsWith(ACME_PATH)) {
            throw ApiException.invalid("该路径保留给证书验证:" + path);
        }
        return path;
    }
}

package com.gateway.manager.audit;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.user.Caller;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * 操作日志。所有修改类请求都由 ApiKeyFilter 统一记录,包括失败和被拒绝的。
 * 业务代码可以用 {@link #note} 补充说明,例如被删除的站点叫什么名字。
 */
@Component
public class Audit {

    private static final Logger log = LoggerFactory.getLogger(Audit.class);
    private static final String DETAIL = "audit.detail";
    private static final int MAX_LENGTH = 500;

    private final JdbcClient jdbc;
    private final String kongAddress;

    Audit(JdbcClient jdbc, GatewayProperties properties) {
        this.jdbc = jdbc;
        // Kong 访问 manager 时,使用的就是管理接口所在的 IP
        this.kongAddress = properties.kongAdminUrl().getHost();
    }

    /** 说明会原样显示给管理员,不要写入密钥。 */
    public static void note(String detail) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            request.setAttribute(DETAIL, detail, RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** 操作此时已经完成,记录失败时只写日志,不影响返回结果。 */
    public void record(HttpServletRequest request, int status, Caller caller) {
        if (request.getMethod().equals("GET") || request.getMethod().equals("HEAD")) {
            return;
        }
        try {
            jdbc.sql("""
                            insert into audit_logs (user_name, method, path, status, detail, ip)
                            values (?, ?, ?, ?, ?, ?)""")
                    .params(caller.name(), request.getMethod(), limit(request.getRequestURI()), status,
                            limit((String) request.getAttribute(DETAIL)), clientIp(request))
                    .update();
        } catch (RuntimeException e) {
            log.error("操作日志写入失败:{} {} {}", caller.name(), request.getMethod(), request.getRequestURI(), e);
        }
    }

    /** 只有从 Kong 转发来的请求才采用 X-Real-IP,其他来源可以随意填写。 */
    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Real-IP");
        return forwarded != null && request.getRemoteAddr().equals(kongAddress) ? limit(forwarded) : request.getRemoteAddr();
    }

    private static String limit(String value) {
        return value == null || value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }
}

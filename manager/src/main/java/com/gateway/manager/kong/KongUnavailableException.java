package com.gateway.manager.kong;

/** 无法连接 Kong、超时或返回了意外的状态码。此时不能确定新配置有没有生效。 */
public class KongUnavailableException extends RuntimeException {

    KongUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.gateway.manager.kong;

/** Kong 校验配置未通过。旧配置继续生效。 */
public class KongRejectedException extends RuntimeException {

    KongRejectedException(String message) {
        super(message);
    }
}

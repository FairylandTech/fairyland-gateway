package com.gateway.manager.certificate;

/** 一个域名正在使用的证书。chain 和 privateKey 是 PEM 文本。 */
public record Certificate(String domain, String chain, String privateKey) {

    @Override
    public String toString() {
        return "Certificate[" + domain + "]"; // 避免私钥进入日志
    }
}

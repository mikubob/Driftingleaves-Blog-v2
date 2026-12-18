package com.xuan.utils;

import cn.hutool.crypto.CryptoException;
import cn.hutool.crypto.digest.DigestUtil;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 随机标识和 SHA-256 摘要工具，不依赖会话、Redis 或业务配置。
 */
public final class TokenUtils {

    /** 生成随机凭据的安全随机源。 */
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenUtils() {
    }

    /**
     * 生成 256 bit 随机值，给 Token、浏览器标识、state 和 ticket 使用。
     *
     * @return 无填充的 URL 安全 Base64 字符串，长度固定为 43
     */
    public static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 按 UTF-8 计算 SHA-256 摘要，用来生成业务版本和敏感标识的 Redis 键。
     *
     * @param value 待摘要文本，不可为 null
     * @return 64 位小写十六进制 SHA-256
     * @throws IllegalStateException JDK 不支持 SHA-256 时抛出异常，不改用其他算法
     */
    public static String digest(String value) {
        try {
            return DigestUtil.sha256Hex(value.getBytes(StandardCharsets.UTF_8));
        } catch (CryptoException exception) {
            throw new IllegalStateException("JDK缺少SHA-256", exception);
        }
    }
}

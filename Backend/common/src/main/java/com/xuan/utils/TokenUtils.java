package com.xuan.utils;

import cn.hutool.crypto.CryptoException;
import cn.hutool.crypto.digest.DigestUtil;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 令牌与摘要工具类 - 提供密码学安全的随机令牌生成与 UTF-8 SHA-256 摘要计算能力
 * 纯无状态工具，不依赖会话、Redis 或外部业务配置，广泛用于令牌、文件名、OAuth State 与脱敏缓存键生成。
 */
public final class TokenUtils {

    /**
     * 密码学安全伪随机数生成器，用于签发高熵随机令牌
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenUtils() {
    }

    /**
     * 生成 256 bit 高熵随机字符串
     * 适用于访问 Token、浏览器标识、随机对象名、OAuth State 与一次性票据生成。
     *
     * @return 无填充的 URL 安全 Base64 编码字符串（固定 43 个字符）
     */
    public static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 按 UTF-8 编码计算输入文本的 SHA-256 十六进制摘要
     * 常用于将邮箱、IP、原始令牌等敏感标识脱敏映射为固定长度的 Redis 键或数据库索引。
     *
     * @param value 待计算摘要的原始文本，不可为 null
     * @return 64 位小写十六进制 SHA-256 摘要字符串
     * @throws IllegalStateException 当前运行环境不支持 SHA-256 算法时抛出，不降级使用弱哈希算法
     */
    public static String digest(String value) {
        try {
            return DigestUtil.sha256Hex(value.getBytes(StandardCharsets.UTF_8));
        } catch (CryptoException exception) {
            throw new IllegalStateException("JDK缺少SHA-256", exception);
        }
    }
}

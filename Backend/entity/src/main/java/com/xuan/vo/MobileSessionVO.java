package com.xuan.vo;

/**
 * 返回手机登录令牌、有效秒数和本人资料。
 *
 * @param token 手机登录令牌
 * @param expiresIn 有效期（秒）
 * @param user 当前用户资料
 */
public record MobileSessionVO(String token, int expiresIn, MeVO user) {

    /**
     * 仅输出类型名，避免泄露登录凭据。
     *
     * @return 隐藏令牌后的会话摘要
     */
    @Override
    public String toString() {
        return "MobileSessionVO";
    }
}

package com.xuan.vo;

/** 返回手机登录令牌、有效秒数和本人资料。 */
public record MobileSessionVO(String token, int expiresIn, MeVO user) {

    @Override
    public String toString() {
        return "MobileSessionVO";
    }
}

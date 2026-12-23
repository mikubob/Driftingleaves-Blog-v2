package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 移动端登录会话视图对象 - 用于封装返回给前端的移动端登录态数据
 * 包含手机登录令牌、有效秒数及当前用户本人资料，适用于移动端登录或刷新会话场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileSessionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 手机登录令牌
     */
    private String token;

    /**
     * 令牌有效期（秒）
     */
    private int expiresIn;

    /**
     * 当前登录用户本人资料
     */
    private MeVO user;

    /**
     * 仅输出类型名，避免日志打印泄露登录凭据
     *
     * @return 隐藏令牌后的会话摘要
     */
    @Override
    public String toString() {
        return "MobileSessionVO";
    }
}

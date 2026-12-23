package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * Web 登录会话视图对象 - 用于封装返回给前端的登录会话数据
 * 包含登录态剩余有效秒数与当前用户本人资料，适用于 Web 端登录成功与会话刷新响应场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 会话过期时间（秒）
     */
    private int expiresIn;

    /**
     * 当前登录用户本人资料
     */
    private MeVO user;
}

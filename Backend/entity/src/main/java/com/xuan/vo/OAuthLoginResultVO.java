package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方登录结果视图对象 - 用于封装返回给前端的 OAuth 登录回调结果数据
 * 包含第三方授权操作类型及登录成功后的会话信息（仅返回 session），适用于第三方账号登录回调场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OAuthLoginResultVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方授权操作类型
     */
    private String operation;

    /**
     * 登录会话信息
     */
    private SessionVO session;
}

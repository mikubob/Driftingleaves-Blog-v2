package com.xuan.enumeration;

/**
 * 第三方授权操作类型枚举 - 定义 OAuth 授权请求、状态流转与临时票据共用的业务意图
 * 用于区分第三方登录入口与个人中心绑定第三方账号入口，防止跨流程混用票据。
 */
public enum OAuthOperation {

    /**
     * 使用第三方账号登录本站
     */
    LOGIN,

    /**
     * 将第三方账号绑定到当前已登录账号
     */
    BIND
}

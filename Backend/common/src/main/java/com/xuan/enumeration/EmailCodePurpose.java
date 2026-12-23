package com.xuan.enumeration;

/**
 * 邮箱验证码用途枚举 - 限定前台邮箱验证码允许的业务场景
 * 仅允许用户注册或前台登录场景使用，不接受后台管理端用途。
 */
public enum EmailCodePurpose {

    /**
     * 新用户邮箱注册校验
     */
    REGISTER,

    /**
     * 已有用户前台邮箱验证码登录
     */
    LOGIN
}

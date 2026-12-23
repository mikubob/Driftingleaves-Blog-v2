package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 当前用户个人信息视图对象 - 用于封装返回给前端的登录用户本人基础资料数据
 * 包含账号基础信息、邮箱、头像、简介、密码设置标记及登录时间，不包含密码哈希与第三方身份标识，适用于个人资料查询与账号设置场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户 ID
     */
    private Long userId;

    /**
     * 登录用户名
     */
    private String username;

    /**
     * 用户昵称
     */
    private String nickname;

    /**
     * 电子邮箱
     */
    private String email;

    /**
     * 头像 URL
     */
    private String avatar;

    /**
     * 个人简介
     */
    private String intro;

    /**
     * 账号状态
     */
    private Integer status;

    /**
     * 是否已设置登录密码
     */
    private boolean hasPassword;

    /**
     * 最后登录时间
     */
    private LocalDateTime lastLoginTime;

    /**
     * 账号创建时间
     */
    private LocalDateTime createTime;

    /**
     * 资料更新时间
     */
    private LocalDateTime updateTime;
}

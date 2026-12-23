package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台用户资料视图对象 - 用于封装返回给前端的管理端用户账号与角色数据
 * 包含用户基础资料、状态、最近登录信息及全部角色列表（不含密码哈希、第三方平台身份或会话信息），适用于后台用户管理与详情查看场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户ID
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
     * 头像URL
     */
    private String avatar;

    /**
     * 个人简介
     */
    private String intro;

    /**
     * 账号启用状态
     */
    private Integer status;

    /**
     * 是否已设置本地登录密码
     */
    private boolean hasPassword;

    /**
     * 最后登录时间
     */
    private LocalDateTime lastLoginTime;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 已分配的角色ID列表
     */
    private List<Long> roleIds;

    /**
     * 最后登录IP地址
     */
    private String lastLoginIp;

    /**
     * 最后登录属地信息
     */
    private String lastLoginLocation;

    /**
     * 已分配的角色概要列表
     */
    private List<UserRoleVO> roles;
}

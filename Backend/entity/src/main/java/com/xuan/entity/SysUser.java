package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.xuan.entity.base.AuditedEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * 系统用户实体类 - 表示系统中的注册账号与个人资料信息
 * 映射 sys_user 表，包含登录凭据、个人资料、账号状态及最近登录记录；停用账号优先通过 status 控制，避免物理删除导致文章作者关联缺失
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("sys_user")
public class SysUser extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，用户ID（Java 层使用 Long，接口响应序列化为字符串）
     */
    @TableId(value = "user_id", type = IdType.AUTO)
    private Long userId;

    /**
     * 登录用户名，全局唯一且不区分大小写
     */
    @TableField("username")
    private String username;

    /**
     * 密码哈希值，采用 BCrypt 算法加密存储；为 NULL 表示未设置本站密码，不能通过账号密码登录
     */
    @TableField("password_hash")
    @ToString.Exclude
    private String passwordHash;

    /**
     * 用户显示昵称
     */
    @TableField("nickname")
    private String nickname;

    /**
     * 绑定电子邮箱，未绑定时为 NULL，应用层会将传入空字符串归一化为 NULL
     */
    @TableField("email")
    private String email;

    /**
     * 用户头像URL
     */
    @TableField("avatar")
    private String avatar;

    /**
     * 个人简介
     */
    @TableField("intro")
    private String intro;

    /**
     * 账号状态：0-禁用，1-启用
     */
    @TableField("status")
    private Integer status;

    /**
     * 最近一次成功登录时间，从未登录过时为 NULL
     */
    @TableField("last_login_time")
    private LocalDateTime lastLoginTime;

    /**
     * 最近一次成功登录的完整IP地址，仅管理端可见
     */
    @TableField("last_login_ip")
    private String lastLoginIp;

    /**
     * 最近一次成功登录的属地信息（省市或国家）
     */
    @TableField("last_login_location")
    private String lastLoginLocation;
}

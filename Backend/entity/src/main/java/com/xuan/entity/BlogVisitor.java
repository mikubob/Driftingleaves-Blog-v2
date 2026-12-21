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
 * 保存访客的访问时间、地域和封禁状态。访客指纹仅用于统计，完整 IP 仅管理端可见。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_visitor")
public class BlogVisitor extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 访客ID
    @TableId(value = "visitor_id", type = IdType.AUTO)
    private Long visitorId;

    // 访客指纹标识
    @TableField("fingerprint")
    private String fingerprint;

    // IP地址
    @TableField("ip_address")
    private String ipAddress;

    // User-Agent
    @TableField("user_agent")
    private String userAgent;

    // 国家
    @TableField("country")
    private String country;

    // 省份
    @TableField("province")
    private String province;

    // 城市
    @TableField("city")
    private String city;

    // 是否拉黑 0-否 1-是
    @TableField("is_blocked")
    private Integer isBlocked;

    // 拉黑截止时间
    @TableField("blocked_until")
    private LocalDateTime blockedUntil;

    // 拉黑IP地址
    @TableField("blocked_ip_address")
    private String blockedIpAddress;

    // 首次访问时间
    @TableField("first_visit_time")
    private LocalDateTime firstVisitTime;

    // 最后访问时间
    @TableField("last_visit_time")
    private LocalDateTime lastVisitTime;
}

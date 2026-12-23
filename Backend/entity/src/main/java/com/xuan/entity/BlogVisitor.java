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
 * 访客统计实体类 - 表示跨主页、博客与简历的匿名访客统计信息
 * 映射 blog_visitor 表，记录访客的访问时间、地域归属与IP封禁状态；访客指纹仅用于访问统计，完整IP仅管理端可见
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

    /**
     * 主键，统计访客ID（非本站注册用户ID）
     */
    @TableId(value = "visitor_id", type = IdType.AUTO)
    private Long visitorId;

    /**
     * 匿名访客指纹标识，仅用于访问去重统计，不作为可信身份或账号封禁依据
     */
    @TableField("fingerprint")
    private String fingerprint;

    /**
     * 最近一次访问IP地址，仅从可信代理链中提取且仅管理端可见
     */
    @TableField("ip_address")
    private String ipAddress;

    /**
     * 最近一次访问的浏览器 User-Agent 标识
     */
    @TableField("user_agent")
    private String userAgent;

    /**
     * 所属国家
     */
    @TableField("country")
    private String country;

    /**
     * 所属省份
     */
    @TableField("province")
    private String province;

    /**
     * 所属城市
     */
    @TableField("city")
    private String city;

    /**
     * 是否拉黑封禁：0-正常，1-已标记封禁；不能替代系统账号的禁用状态
     */
    @TableField("is_blocked")
    private Integer isBlocked;

    /**
     * 拉黑封禁截止时间；已封禁且为 NULL 时表示不自动到期
     */
    @TableField("blocked_until")
    private LocalDateTime blockedUntil;

    /**
     * 封禁时锁定的IP地址，未封禁时为 NULL
     */
    @TableField("blocked_ip_address")
    private String blockedIpAddress;

    /**
     * 首次访问时间
     */
    @TableField("first_visit_time")
    private LocalDateTime firstVisitTime;

    /**
     * 最近一次访问时间
     */
    @TableField("last_visit_time")
    private LocalDateTime lastVisitTime;
}

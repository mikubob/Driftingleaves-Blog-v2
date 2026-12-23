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
 * RSS邮件订阅实体类 - 表示用户的博客更新邮件订阅信息
 * 映射 blog_rss_subscription 表，每个用户仅保留一条订阅记录，处于待验证或已订阅状态的记录独占对应邮箱地址
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_rss_subscription")
public class BlogRssSubscription extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，订阅ID
     */
    @TableId(value = "subscription_id", type = IdType.AUTO)
    private Long subscriptionId;

    /**
     * 订阅用户ID，从当前登录会话读取，单用户全局唯一
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 订阅接收电子邮箱，经应用归一化并通过邮件验证，不直接信任登录资料邮箱
     */
    @TableField("email")
    private String email;

    /**
     * 订阅状态：0-待验证，1-已订阅，2-已退订；更换邮箱后必须重新验证
     */
    @TableField("status")
    private Integer status;

    /**
     * 当前邮箱验证通过时间
     */
    @TableField("verified_at")
    private LocalDateTime verifiedAt;

    /**
     * 最近一次激活订阅时间
     */
    @TableField("subscribe_time")
    private LocalDateTime subscribeTime;

    /**
     * 最近一次退订时间，已订阅状态下为 NULL
     */
    @TableField("unsubscribe_time")
    private LocalDateTime unsubscribeTime;
}

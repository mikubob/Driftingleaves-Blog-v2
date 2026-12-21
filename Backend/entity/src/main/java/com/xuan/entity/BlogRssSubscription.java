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
 * 每个用户保留一条订阅，待验证或已订阅记录独占邮箱。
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

    // 订阅ID
    @TableId(value = "subscription_id", type = IdType.AUTO)
    private Long subscriptionId;

    // 用户ID
    @TableField("user_id")
    private Long userId;

    // 电子邮箱
    @TableField("email")
    private String email;

    // 状态
    @TableField("status")
    private Integer status;

    // 验证时间
    @TableField("verified_at")
    private LocalDateTime verifiedAt;

    // 订阅时间
    @TableField("subscribe_time")
    private LocalDateTime subscribeTime;

    // 退订时间
    @TableField("unsubscribe_time")
    private LocalDateTime unsubscribeTime;
}

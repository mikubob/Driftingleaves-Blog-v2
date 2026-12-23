package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 个人订阅视图对象 - 用于封装返回给前端的当前用户订阅状态数据
 * 包含订阅邮箱、状态及验证/订阅/退订时间（不返回内部轮次、票据或所属用户字段），适用于用户查询与管理个人订阅场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 订阅记录ID
     */
    private Long subscriptionId;

    /**
     * 订阅电子邮箱
     */
    private String email;

    /**
     * 订阅状态
     */
    private Integer status;

    /**
     * 邮箱验证通过时间
     */
    private LocalDateTime verifiedAt;

    /**
     * 订阅生效时间
     */
    private LocalDateTime subscribeTime;

    /**
     * 退订时间
     */
    private LocalDateTime unsubscribeTime;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}

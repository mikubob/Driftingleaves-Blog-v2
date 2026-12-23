package com.xuan.vo;

import com.xuan.entity.BlogRssSubscription;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台订阅记录视图对象 - 用于封装返回给前端的管理端 RSS/邮件订阅数据
 * 包含订阅 ID、关联用户 ID、订阅邮箱、状态及验证/订阅/退订时间节点，适用于后台订阅列表与管理场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 订阅记录ID
     */
    private Long subscriptionId;

    /**
     * 关联用户ID
     */
    private Long userId;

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

    /**
     * 从 RSS 订阅实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row RSS 订阅实体对象
     * @return 后台订阅记录视图对象，入参为空时返回 null
     */
    public static SubscriptionAdminVO from(BlogRssSubscription row) {
        if (row == null) {
            return null;
        }
        SubscriptionAdminVO result = new SubscriptionAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

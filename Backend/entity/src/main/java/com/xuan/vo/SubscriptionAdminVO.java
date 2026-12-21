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

/** 后台订阅记录。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 订阅ID */
    private Long subscriptionId;

    /** 用户ID */
    private Long userId;

    /** 电子邮箱 */
    private String email;

    /** 状态 */
    private Integer status;

    /** 验证时间 */
    private LocalDateTime verifiedAt;

    /** 订阅时间 */
    private LocalDateTime subscribeTime;

    /** 退订时间 */
    private LocalDateTime unsubscribeTime;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static SubscriptionAdminVO from(BlogRssSubscription row) {
        if (row == null) {
            return null;
        }
        SubscriptionAdminVO result = new SubscriptionAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

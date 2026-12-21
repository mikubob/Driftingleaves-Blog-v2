package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 邮箱仅供本人和ALL后台查看，后台按字面包含分页筛选。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class SubscriptionQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 电子邮箱
    @Size(min = 1, max = 254)
    private String email;

    // 用户ID
    private String userId;

    // 状态
    @Min(0)
    @Max(2)
    private Integer status;

    /**
     * 设置邮箱地址，去掉首尾空白。
     *
     * @param email 请求传入的邮箱地址
     */
    public void setEmail(String email) {
        this.email = email == null ? null : email.strip();
    }
}

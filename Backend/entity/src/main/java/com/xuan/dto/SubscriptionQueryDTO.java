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
 * 邮件订阅查询请求参数对象 - 用于后台分页筛选用户邮件订阅记录
 * 继承通用分页查询条件，支持按邮箱字面包含、用户 ID 与订阅状态筛选；邮箱信息仅限本人及具备 ALL 数据范围的后台查看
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

    /**
     * 电子邮箱筛选关键词，长度 1-254 个字符，按字面包含匹配
     */
    @Size(min = 1, max = 254)
    private String email;

    /**
     * 订阅所属用户 ID
     */
    private String userId;

    /**
     * 订阅状态筛选值，取值范围 0-2
     */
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

package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台留言查询请求参数对象 - 用于管理后台分页筛选全站留言
 * 继承本人留言分页查询条件，补充用户 ID、悄悄话标记、时间区间及父级 ID 筛选（parentId 为 0 时查根节点，未传时保留平铺分页），查询须具备 ALL 数据范围
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MessageAdminQueryDTO extends MessageOwnQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 发布者用户 ID
     */
    private String userId;

    /**
     * 是否悄悄话（0-否，1-是）
     */
    @Min(0)
    @Max(1)
    private Integer isSecret;

    /**
     * 查询开始时间
     */
    private String begin;

    /**
     * 查询结束时间
     */
    private String end;

    /**
     * 父级留言 ID，传 0 时仅筛选根节点，省略时查询全部层级
     */
    @Pattern(regexp = "0")
    private String parentId;
}

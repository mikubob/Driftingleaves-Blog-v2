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
 * 后台友链查询请求参数对象 - 封装后台友链管理列表的多条件分页筛选条件
 * 继承关键词分页查询参数，支持按友链名称/网址关键词、审核状态、来源类型与申请人 ID 组合筛选，适用于后台友链分页查询接口
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkQueryDTO extends KeywordPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 友链状态（0-待审 1-通过 2-下架）
     */
    @Min(0)
    @Max(2)
    private Integer status;

    /**
     * 友链来源（APPLICATION-用户申请 ADMIN-后台创建）
     */
    @Pattern(regexp = "APPLICATION|ADMIN")
    private String source;

    /**
     * 申请人用户 ID
     */
    private String applicantId;
}

package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 关键词与状态分页查询请求参数对象 - 封装按关键词和启停状态组合检索的分页条件
 * 继承关键词分页查询参数，补充二元启停状态筛选字段，作为用户、经历等后台列表查询参数的基类
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class KeywordStatusQueryDTO extends KeywordPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 启停状态（0-禁用 1-启用）
     */
    @Min(0)
    @Max(1)
    private Integer status;
}

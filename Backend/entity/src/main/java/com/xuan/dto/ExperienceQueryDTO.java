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
 * 后台经历查询请求参数对象 - 封装后台管理个人经历列表的多条件分页筛选条件
 * 继承关键词与状态分页查询参数，支持按经历类型、标题关键词与启停状态组合查询，适用于后台经历分页查询接口
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ExperienceQueryDTO extends KeywordStatusQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 经历类型（0-工作 1-项目 2-教育）
     */
    @Min(0)
    @Max(2)
    private Integer experienceType;
}

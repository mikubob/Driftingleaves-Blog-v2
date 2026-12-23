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
 * 公开经历查询请求参数对象 - 封装前台分页查询个人经历列表的筛选条件
 * 继承通用分页查询参数，仅允许按经历类型筛选展示内容，适用于前台关于页或个人经历查询接口
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ExperiencePublicQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 经历类型（0-工作 1-项目 2-教育）
     */
    @Min(0)
    @Max(2)
    private Integer experienceType;
}

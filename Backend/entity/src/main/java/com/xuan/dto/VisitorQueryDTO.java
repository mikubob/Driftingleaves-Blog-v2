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
 * 访客清单查询请求参数对象 - 用于后台分页检索全站访客记录
 * 继承通用分页查询条件，支持按国家、省份、城市与拉黑状态筛选；访客原始清单仅向具备 ALL 数据范围的后台提供，不支持任意排序
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class VisitorQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 访客所属国家，长度 1-64 个字符
     */
    @Size(min = 1, max = 64)
    private String country;

    /**
     * 访客所属省份，长度 1-64 个字符
     */
    @Size(min = 1, max = 64)
    private String province;

    /**
     * 访客所属城市，长度 1-64 个字符
     */
    @Size(min = 1, max = 64)
    private String city;

    /**
     * 是否已拉黑（0-正常，1-已拉黑）
     */
    @Min(0)
    @Max(1)
    private Integer isBlocked;
}

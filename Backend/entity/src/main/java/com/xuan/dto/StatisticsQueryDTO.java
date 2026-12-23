package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 统计报表查询请求参数对象 - 用于统计总览和趋势数据查询
 * 继承统计日期区间查询条件，并支持按站点编码筛选对应站点的统计指标
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class StatisticsQueryDTO extends StatisticsRangeQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 站点编码（home、blog 或 cv）
     */
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;
}

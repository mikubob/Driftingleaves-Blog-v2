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
 * 统计总览和趋势按日期及站点筛选。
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

    // 站点编码
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;
}

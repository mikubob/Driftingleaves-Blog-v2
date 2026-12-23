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
 * 访问来源排行查询请求参数对象 - 用于按站点筛选访问来源排行榜
 * 继承统计排行查询条件（日期区间与条数上限），并支持按站点编码进一步过滤
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class RefererRankingQueryDTO extends RankingQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 站点编码（home、blog 或 cv）
     */
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;
}

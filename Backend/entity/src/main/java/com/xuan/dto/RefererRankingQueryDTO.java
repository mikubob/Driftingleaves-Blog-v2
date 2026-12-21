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
 * 访问来源排行还允许按站点筛选。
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

    // 站点编码
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;
}

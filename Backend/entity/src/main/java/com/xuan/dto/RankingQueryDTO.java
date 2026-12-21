package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 排行查询共用日期区间和返回条数。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class RankingQueryDTO extends StatisticsRangeQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 返回条数上限
    @Builder.Default
    @Min(1)
    @Max(100)
    private Integer limit = 10;

    /**
     * 设置返回条数，传入 null 时使用 10。
     *
     * @param limit 请求传入的返回条数
     */
    public void setLimit(Integer limit) {
        this.limit = limit == null ? 10 : limit;
    }
}

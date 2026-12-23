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
 * 统计排行查询请求参数对象 - 用于统计报表的排行榜查询
 * 继承统计日期区间查询条件，并统一指定排行结果的返回条数上限（默认 10 条，最多 100 条）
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

    /**
     * 排行返回条数上限，取值范围 1-100，默认值为 10
     */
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

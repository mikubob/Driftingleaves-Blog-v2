package com.xuan.dto;

import cn.hutool.core.util.ObjectUtil;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * UTC自然日区间由业务层成对检查，排行入口仅接收limit而不接收siteCode。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StatisticsQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 开始时间
    private String begin;

    // 结束时间
    private String end;

    // 站点编码
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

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
        this.limit = ObjectUtil.defaultIfNull(limit, 10);
    }
}

package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;

/**
 * 统计报表共用的 UTC 自然日区间。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public abstract class StatisticsRangeQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 开始时间
    private String begin;

    // 结束时间
    private String end;
}

package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;

/**
 * 统计日期区间基础请求参数对象 - 用于各类统计报表共用的日期范围筛选
 * 包含 UTC 自然日起止日期字段，由统计总览、趋势及排行榜等具体查询对象继承复用
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public abstract class StatisticsRangeQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 统计开始日期（UTC 自然日）
     */
    private String begin;

    /**
     * 统计结束日期（UTC 自然日）
     */
    private String end;
}

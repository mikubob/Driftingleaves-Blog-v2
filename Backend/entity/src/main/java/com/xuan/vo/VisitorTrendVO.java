package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * 访客增长趋势视图对象 - 用于封装返回给前端的新增访客与累计新增访客时序统计数据
 * 根据当前保留的明细按周期统计新增与累计访客数（所有计数以十进制字符串返回），适用于后台访客增长趋势图表展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VisitorTrendVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 统计周期起始日期
     */
    private LocalDate date;

    /**
     * 统计粒度：day、month、year，对应 date 为该周期的起始日
     */
    private String granularity;

    /**
     * 周期内新增访客数（十进制大整数字符串）
     */
    private String newVisitorCount;

    /**
     * 截至该周期的累计新增访客数（十进制大整数字符串）
     */
    private String cumulativeNewVisitorCount;
}

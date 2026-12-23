package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * 页面浏览趋势视图对象 - 用于封装返回给前端的站点浏览量与访客数时序统计数据
 * 根据当前保留的明细按周期聚合浏览量与访客数（所有计数以十进制字符串返回），适用于后台流量趋势折线图展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ViewTrendVO implements Serializable {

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
     * 周期内页面浏览量（十进制大整数字符串）
     */
    private String pageViewCount;

    /**
     * 周期内独立访客数（十进制大整数字符串）
     */
    private String visitorCount;
}

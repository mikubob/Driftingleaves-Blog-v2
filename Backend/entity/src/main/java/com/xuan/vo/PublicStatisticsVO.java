package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 站点公开统计视图对象 - 用于封装返回给前端的博客公开概览指标数据
 * 根据当前保留的明细统计文章、分类、标签及访问量指标（所有计数以十进制字符串返回），适用于前台站点统计卡片展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PublicStatisticsVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 已发布文章总数（十进制大整数字符串）
     */
    private String articleCount;

    /**
     * 分类总数（十进制大整数字符串）
     */
    private String categoryCount;

    /**
     * 标签总数（十进制大整数字符串）
     */
    private String tagCount;

    /**
     * 累计页面浏览量（十进制大整数字符串）
     */
    private String pageViewCount;

    /**
     * 今日页面浏览量（十进制大整数字符串）
     */
    private String todayPageViewCount;

    /**
     * 累计独立访客数（十进制大整数字符串）
     */
    private String visitorCount;
}

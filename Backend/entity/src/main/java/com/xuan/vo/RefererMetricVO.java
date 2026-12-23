package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 访问来源统计视图对象 - 用于封装返回给前端的流量来源域名聚合数据
 * 按来源域名汇总浏览量与独立访客数（无来源时 source 为空字符串表示直接访问），适用于后台访问来源分析报表场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefererMetricVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 来源域名，空字符串表示直接访问
     */
    private String source;

    /**
     * 浏览量（十进制大整数字符串）
     */
    private String pageViewCount;

    /**
     * 独立访客数（十进制大整数字符串）
     */
    private String visitorCount;
}

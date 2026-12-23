package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 省份访客统计视图对象 - 用于封装返回给前端的地域访客分布数据
 * 根据当前保留的访问明细聚合省份与访客数（所有计数以十进制字符串返回），适用于后台访客地域分布图表场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProvinceMetricVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 省份名称
     */
    private String province;

    /**
     * 访客数量（十进制大整数字符串）
     */
    private String visitorCount;
}

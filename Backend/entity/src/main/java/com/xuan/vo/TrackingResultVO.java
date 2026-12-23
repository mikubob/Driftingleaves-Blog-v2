package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 访问埋点上报结果视图对象 - 用于封装返回给前端的页面访问记录上报结果数据
 * 包含本次访问事件是否成功入库记录的状态标识，适用于前台浏览埋点上报接口响应场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrackingResultVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 本次访问记录是否保存成功
     */
    private boolean recorded;
}

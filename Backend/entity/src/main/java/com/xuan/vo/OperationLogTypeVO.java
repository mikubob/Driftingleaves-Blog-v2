package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 操作日志类型视图对象 - 用于封装返回给前端的操作类型下拉选项数据
 * 包含操作类型编码和中文展示名称，适用于后台操作日志筛选下拉框展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OperationLogTypeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 操作类型编码
     */
    private String code;

    /**
     * 操作类型中文展示名称
     */
    private String label;
}

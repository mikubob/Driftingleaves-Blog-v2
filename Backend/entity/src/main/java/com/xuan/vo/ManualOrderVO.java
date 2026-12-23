package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 手动排序项视图对象 - 用于封装返回给前端的手动拖拽排序记录数据
 * 仅包含排序页所需的记录主键、展示名称及当前排序权重，适用于后台各类列表手动排序配置场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ManualOrderVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 记录主键 ID
     */
    private Long id;

    /**
     * 展示名称
     */
    private String label;

    /**
     * 排序权重
     */
    private int sortOrder;
}

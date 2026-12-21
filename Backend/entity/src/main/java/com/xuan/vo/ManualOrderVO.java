package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/** 排序页所需的记录字段。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ManualOrderVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 记录 ID */
    private Long id;

    /** 展示名称 */
    private String label;

    /** 排序权重 */
    private int sortOrder;
}

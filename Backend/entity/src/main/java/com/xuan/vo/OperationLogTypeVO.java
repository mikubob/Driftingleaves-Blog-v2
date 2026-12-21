package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/** 返回操作类型码和中文名称。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OperationLogTypeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 操作类型编码 */
    private String code;

    /** 展示名称 */
    private String label;
}

package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 批量二元状态更新请求参数对象 - 封装批量启停或开关类状态变更参数
 * 继承批量 ID 列表参数，统一将选中目标的状态设置为 0 或 1，单个目标同样以单元素列表提交，适用于各类批量启停接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class BatchBinaryStatusDTO extends BatchIdsDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 目标状态（0 或 1，具体业务含义由各接口定义）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status;
}

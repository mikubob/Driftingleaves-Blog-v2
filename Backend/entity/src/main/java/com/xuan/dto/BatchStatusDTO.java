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
 * 批量状态更新请求参数对象 - 封装将选中资源批量切换至目标状态的参数
 * 继承批量 ID 列表参数，包含目标状态字段（取值 1 或 2），具体业务含义由各调用入口决定，适用于审核、上下架等批量状态操作接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class BatchStatusDTO extends BatchIdsDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 目标状态（取值范围 1-2，业务含义由各接口决定）
     */
    @NotNull
    @Min(1)
    @Max(2)
    private Integer status;
}

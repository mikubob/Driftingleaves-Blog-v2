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
 * 友链批量状态更新请求参数对象 - 封装批量审核或上下架友链的目标状态参数
 * 继承批量 ID 列表参数，支持将选中友链统一设置为待审（0）、通过（1）或下架（2），适用于后台批量变更友链状态接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkBatchStatusDTO extends BatchIdsDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 友链状态（0-待审 1-通过 2-下架）
     */
    @NotNull
    @Min(0)
    @Max(2)
    private Integer status;
}

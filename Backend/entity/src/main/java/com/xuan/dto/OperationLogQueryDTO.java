package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 操作日志只允许已声明筛选，类型与模块仅收ASCII标识。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class OperationLogQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 用户ID
    private String userId;

    // 目标ID
    private String targetId;

    // 操作类型
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,32}", message = "{validation.code32}")
    private String operationType;

    // 操作目标
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,100}", message = "{validation.code100}")
    private String operationTarget;

    // 操作结果
    @Min(0)
    @Max(1)
    private Integer result;

    // 开始时间
    private String begin;

    // 结束时间
    private String end;
}

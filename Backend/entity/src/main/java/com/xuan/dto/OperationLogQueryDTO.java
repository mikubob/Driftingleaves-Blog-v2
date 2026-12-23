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
 * 操作日志查询请求参数对象 - 用于后台分页筛选系统操作日志
 * 继承通用分页查询条件，仅允许已声明的用户、目标、操作类型、操作模块、执行结果与时间区间筛选，类型与模块仅接收 ASCII 标识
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

    /**
     * 操作人用户 ID
     */
    private String userId;

    /**
     * 操作目标资源 ID
     */
    private String targetId;

    /**
     * 操作类型编码，1-32 位字母、数字、冒号、下划线或连字符
     */
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,32}", message = "{validation.code32}")
    private String operationType;

    /**
     * 操作目标模块编码，1-100 位字母、数字、冒号、下划线或连字符
     */
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,100}", message = "{validation.code100}")
    private String operationTarget;

    /**
     * 操作执行结果（0-失败，1-成功）
     */
    @Min(0)
    @Max(1)
    private Integer result;

    /**
     * 查询开始时间
     */
    private String begin;

    /**
     * 查询结束时间
     */
    private String end;
}

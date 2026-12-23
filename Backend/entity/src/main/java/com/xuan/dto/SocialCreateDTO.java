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
 * 社交链接创建请求参数对象 - 用于后台新增社交平台链接
 * 继承社交链接资料写入字段，额外指定条目的初始启用状态
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class SocialCreateDTO extends SocialWriteDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 初始状态（0-停用，1-启用）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status;
}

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
 * 创建个人经历请求参数对象 - 封装后台新增工作、项目或教育经历的参数
 * 继承经历写入资料参数，额外指定记录的初始启用状态，适用于后台新增经历接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ExperienceCreateDTO extends ExperienceWriteDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 初始状态（0-隐藏/禁用 1-展示/启用）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status;
}

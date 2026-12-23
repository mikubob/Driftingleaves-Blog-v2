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
 * 音乐创建请求参数对象 - 用于后台新增音乐条目
 * 继承音乐写入请求对象的资料字段及专辑、覆盖项校验规则，额外指定音乐的初始启用状态
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MusicCreateDTO extends MusicWriteDTO {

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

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
 * 创建友链请求参数对象 - 封装后台新建友链的资料与初始审核状态
 * 继承友链写入资料参数，额外指定初始状态（默认 0-待审），适用于后台新增友链接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkCreateDTO extends LinkWriteDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 初始状态（0-待审 1-通过 2-下架，默认 0）
     */
    @NotNull
    @Min(0)
    @Max(2)
    private Integer status = 0;
}

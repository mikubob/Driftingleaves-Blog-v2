package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 本人留言查询请求参数对象 - 用于分页查询当前用户的留言列表
 * 继承通用分页查询条件并支持按留言状态筛选，用户身份由服务端会话确定
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MessageOwnQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 留言审核状态筛选值，取值范围 0-2
     */
    @Min(0)
    @Max(2)
    private Integer status;
}

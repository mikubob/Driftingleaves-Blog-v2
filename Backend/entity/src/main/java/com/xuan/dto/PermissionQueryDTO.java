package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 按编码或名称里的文字查权限，模块和状态要精确匹配。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class PermissionQueryDTO extends KeywordStatusQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 所属模块
    @Pattern(regexp = "[a-z][a-z0-9_]{0,31}", message = "{validation.lowercaseCode32}")
    private String module;

    /**
     * 设置所属模块，去掉首尾空白。
     *
     * @param module 请求传入的所属模块
     */
    public void setModule(String module) {
        this.module = module == null ? null : module.strip();
    }
}

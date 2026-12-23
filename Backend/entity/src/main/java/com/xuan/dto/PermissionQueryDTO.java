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
 * 权限查询请求参数对象 - 用于后台分页检索系统权限列表
 * 继承关键词与状态查询条件，支持按权限编码或名称模糊匹配，所属模块与启用状态按精确条件筛选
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

    /**
     * 所属业务模块编码，小写字母开头，最多 32 位小写字母、数字或下划线
     */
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

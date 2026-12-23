package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 角色创建请求参数对象 - 用于后台新增系统角色定义
 * 包含角色编码、角色名称、描述说明、数据范围与启用状态；新建角色默认启用且数据范围为 SELF，权限与菜单需另行授权配置
 */
@Data
@NoArgsConstructor
public class RoleCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 角色编码，小写字母开头，最多 64 位小写字母、数字或下划线
     */
    @NotNull
    @Pattern(regexp = "[a-z][a-z0-9_]{0,63}", message = "{validation.lowercaseCode64}")
    private String roleCode;

    /**
     * 角色名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String roleName;

    /**
     * 角色描述说明，最多 255 个字符
     */
    @Size(max = 255)
    private String description;

    /**
     * 数据权限范围（ALL-全部数据，SELF-仅本人数据），默认值为 SELF
     */
    @NotNull
    @Pattern(regexp = "ALL|SELF", message = "{validation.dataScope}")
    private String dataScope = "SELF";

    /**
     * 角色启用状态（0-停用，1-启用），默认值为 1
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    /**
     * 设置角色编码，去掉首尾空白。
     *
     * @param value 请求传入的角色编码
     */
    public void setRoleCode(String value) {
        roleCode = value == null ? null : value.strip();
    }

    /**
     * 设置角色名称，去掉首尾空白。
     *
     * @param value 请求传入的角色名称
     */
    public void setRoleName(String value) {
        roleName = value == null ? null : value.strip();
    }

    /**
     * 设置描述，空白内容按 null 处理。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置数据范围，去掉首尾空白。
     *
     * @param value 请求传入的数据范围
     */
    public void setDataScope(String value) {
        dataScope = value == null ? null : value.strip();
    }
}

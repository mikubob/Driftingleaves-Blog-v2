package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 新建权限默认启用，不会自动授予任何角色。
 */
@Data
@NoArgsConstructor
public class PermissionCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 权限编码
    @NotNull
    @TextLength(min = 1, max = 100)
    @Pattern(regexp = "admin:access|[a-z][a-z0-9]*:[a-z][A-Za-z0-9]*:[a-z][A-Za-z0-9]*", message = "{validation.permissionCode}")
    private String permissionCode;

    // 权限名称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String permissionName;

    // 所属模块
    @NotNull
    @Pattern(regexp = "[a-z][a-z0-9_]{0,31}", message = "{validation.lowercaseCode32}")
    private String module;

    // 描述
    @TextLength(max = 255)
    private String description;

    // 状态
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    /**
     * 设置权限编码，去掉首尾空白。
     *
     * @param value 请求传入的权限编码
     */
    public void setPermissionCode(String value) {
        permissionCode = value == null ? null : value.strip();
    }

    /**
     * 设置权限名称，去掉首尾空白。
     *
     * @param value 请求传入的权限名称
     */
    public void setPermissionName(String value) {
        permissionName = value == null ? null : value.strip();
    }

    /**
     * 设置所属模块，去掉首尾空白。
     *
     * @param value 请求传入的所属模块
     */
    public void setModule(String value) {
        module = value == null ? null : value.strip();
    }

    /**
     * 设置描述，空白内容按 null 处理。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

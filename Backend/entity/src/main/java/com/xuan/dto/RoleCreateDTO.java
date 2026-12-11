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
 * 新建角色默认启用、范围为 SELF，权限要另外配置。
 */
@Data
@NoArgsConstructor
public class RoleCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 角色编码
    @NotNull
    @Pattern(regexp = "[a-z][a-z0-9_]{0,63}", message = "{validation.lowercaseCode64}")
    private String roleCode;

    // 角色名称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String roleName;

    // 描述
    @TextLength(max = 255)
    private String description;

    // 数据范围 ALL-全部 SELF-本人
    @NotNull
    @Pattern(regexp = "ALL|SELF", message = "{validation.dataScope}")
    private String dataScope = "SELF";

    // 状态
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    public void setRoleCode(String value) {
        roleCode = value == null ? null : value.strip();
    }

    public void setRoleName(String value) {
        roleName = value == null ? null : value.strip();
    }

    public void setDescription(String value) {
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    public void setDataScope(String value) {
        dataScope = value == null ? null : value.strip();
    }
}

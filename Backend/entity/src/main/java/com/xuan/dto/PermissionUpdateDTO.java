package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;

/**
 * 修改权限要填全，编码不能改，可空的说明也要传。
 */
@Data
@NoArgsConstructor
public class PermissionUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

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

    // 是否传入描述
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean descriptionPresent;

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
        descriptionPresent = true;
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 检查是否提交了权限描述，显式传空可清除原值。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.descriptionReopen}")
    public boolean isCompleteReplace() {
        return descriptionPresent;
    }
}

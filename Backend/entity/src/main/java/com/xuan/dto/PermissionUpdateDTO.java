package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;

/**
 * 权限更新请求参数对象 - 用于后台全量更新权限基础信息
 * 包含权限名称、所属模块和描述说明；权限编码不可修改，可空的描述字段也必须显式提交以区分保留与清空
 */
@Data
@NoArgsConstructor
public class PermissionUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 权限名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String permissionName;

    /**
     * 所属业务模块编码，小写字母开头，最多 32 位小写字母、数字或下划线
     */
    @NotNull
    @Pattern(regexp = "[a-z][a-z0-9_]{0,31}", message = "{validation.lowercaseCode32}")
    private String module;

    /**
     * 权限描述说明，最多 255 个字符，传空字符串或 null 表示清空
     */
    @Size(max = 255)
    private String description;

    /**
     * 标记请求中是否显式传入了描述字段
     */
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

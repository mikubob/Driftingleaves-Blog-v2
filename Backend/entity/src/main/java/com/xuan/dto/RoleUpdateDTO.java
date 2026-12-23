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
 * 角色更新请求参数对象 - 用于后台全量更新角色基础资料
 * 包含角色名称、描述说明和数据范围；角色编码不可修改，启用状态通过单独接口批量变更，可空的描述字段必须显式提交
 */
@Data
@NoArgsConstructor
public class RoleUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 角色名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String roleName;

    /**
     * 角色描述说明，最多 255 个字符，传空字符串或 null 表示清空
     */
    @Size(max = 255)
    private String description;

    /**
     * 数据权限范围（ALL-全部数据，SELF-仅本人数据）
     */
    @NotNull
    @Pattern(regexp = "ALL|SELF", message = "{validation.dataScope}")
    private String dataScope;

    /**
     * 标记请求中是否显式传入了描述字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean descriptionPresent;

    /**
     * 设置角色名称，去掉首尾空白。
     *
     * @param value 请求传入的角色名称
     */
    public void setRoleName(String value) {
        roleName = value == null ? null : value.strip();
    }

    /**
     * 设置数据范围，去掉首尾空白。
     *
     * @param value 请求传入的数据范围
     */
    public void setDataScope(String value) {
        dataScope = value == null ? null : value.strip();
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
     * 检查是否提交了角色描述，显式传空可清除原值。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.descriptionReopen}")
    public boolean isCompleteReplace() {
        return descriptionPresent;
    }
}

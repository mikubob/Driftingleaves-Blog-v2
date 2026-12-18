package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
 * 创建菜单只收这些字段，父节点要明确传入；按钮默认隐藏，其余按菜单约定取默认值。
 */
@Data
@NoArgsConstructor
public class MenuCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 父级ID
    private Long parentId;

    // 菜单编码
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,64}", message = "{validation.code64}")
    private String menuCode;

    // 菜单名称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String menuName;

    // 菜单类型
    @NotNull
    @Pattern(regexp = "D|M|B", message = "{validation.menuType}")
    private String menuType;

    // 路由名称
    @Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,63}", message = "{validation.letterCode64}")
    private String routeName;

    // 路由路径
    @TextLength(max = 255)
    private String path;

    // 前端组件路径
    @TextLength(max = 255)
    private String component;

    // 图标
    @TextLength(max = 64)
    private String icon;

    // 权限ID
    private Long permissionId;

    // 排序权重
    @NotNull
    private Integer sortOrder = 0;

    // 是否显示 0-隐藏 1-显示
    @Min(0)
    @Max(1)
    private Integer isVisible;

    // 是否缓存页面 0-否 1-是
    @NotNull
    @Min(0)
    @Max(1)
    private Integer keepAlive = 0;

    // 状态
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    // 是否传入父级ID
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean parentPresent;

    // 是否传入显示状态
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean visiblePresent;

    /**
     * 设置父级 ID，并记录该字段已提交。
     *
     * @param value 请求传入的父级 ID
     */
    public void setParentId(Long value) {
        parentPresent = true;
        parentId = value;
    }

    /**
     * 设置菜单编码，去掉首尾空白。
     *
     * @param value 请求传入的菜单编码
     */
    public void setMenuCode(String value) {
        menuCode = value == null ? null : value.strip();
    }

    /**
     * 设置菜单名称，去掉首尾空白。
     *
     * @param value 请求传入的菜单名称
     */
    public void setMenuName(String value) {
        menuName = value == null ? null : value.strip();
    }

    /**
     * 设置菜单类型，去掉首尾空白。
     *
     * @param value 请求传入的菜单类型
     */
    public void setMenuType(String value) {
        menuType = value == null ? null : value.strip();
    }

    /**
     * 设置路由名称，空白内容按 null 处理。
     *
     * @param value 请求传入的路由名称
     */
    public void setRouteName(String value) {
        routeName = clean(value);
    }

    /**
     * 设置路由路径，空白内容按 null 处理。
     *
     * @param value 请求传入的路由路径
     */
    public void setPath(String value) {
        path = clean(value);
    }

    /**
     * 设置组件路径，空白内容按 null 处理。
     *
     * @param value 请求传入的组件路径
     */
    public void setComponent(String value) {
        component = clean(value);
    }

    /**
     * 设置图标，空白内容按 null 处理。
     *
     * @param value 请求传入的图标
     */
    public void setIcon(String value) {
        icon = clean(value);
    }

    /**
     * 设置菜单显示状态，并记录该字段已提交。
     *
     * @param value 请求传入的菜单显示状态
     */
    public void setIsVisible(Integer value) {
        visiblePresent = true;
        isVisible = value;
    }

    /**
     * 获取菜单可见状态。未传时，按钮默认隐藏，其他菜单默认显示。
     *
     * @return 显式提交的值或按菜单类型决定的默认值
     */
    public Integer getIsVisible() {
        int defaultVisibility = "B".equals(menuType) ? 0 : 1;
        return visiblePresent ? isVisible : defaultVisibility;
    }

    /**
     * 检查是否提交了上级菜单；可见状态可以省略，但传入时必须有值。
     *
     * @return 是否提交父级字段且显示状态符合要求
     */
    @AssertTrue(message = "{validation.menuParentAndVisibility}")
    public boolean isCompleteCreate() {
        return parentPresent && (!visiblePresent || isVisible != null);
    }

    /**
     * 去掉路由、组件和图标字段的首尾空白，空白内容转为 null。
     */
    private String clean(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
 * 创建菜单请求参数对象 - 封装后台新增目录、菜单或按钮节点的提交参数
 * 包含父级 ID、菜单编码、名称、类型、路由、组件、图标、关联权限、排序权重、显示状态、缓存标记与启停状态；父节点须显式传入，按钮类型默认隐藏，其余字段按菜单约定取默认值，适用于后台新增菜单接口
 */
@Data
@NoArgsConstructor
public class MenuCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 父级菜单 ID（必须显式传入，根节点传 null 或 0 由业务约定）
     */
    private Long parentId;

    /**
     * 菜单编码（1-64 位字母、数字、冒号、下划线或连字符）
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9:_-]{1,64}", message = "{validation.code64}")
    private String menuCode;

    /**
     * 菜单名称（长度 1-64 位）
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String menuName;

    /**
     * 菜单类型（D-目录 M-菜单 B-按钮）
     */
    @NotNull
    @Pattern(regexp = "D|M|B", message = "{validation.menuType}")
    private String menuType;

    /**
     * 前端路由名称（字母开头，1-64 位字母、数字或下划线，可选）
     */
    @Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,63}", message = "{validation.letterCode64}")
    private String routeName;

    /**
     * 前端路由路径（可选，最长 255 位）
     */
    @Size(max = 255)
    private String path;

    /**
     * 前端组件路径（可选，最长 255 位）
     */
    @Size(max = 255)
    private String component;

    /**
     * 菜单图标标识（可选，最长 64 位）
     */
    @Size(max = 64)
    private String icon;

    /**
     * 关联权限 ID（可选）
     */
    private Long permissionId;

    /**
     * 排序权重（默认 0）
     */
    @NotNull
    private Integer sortOrder = 0;

    /**
     * 是否显示（0-隐藏 1-显示；未传时按钮默认 0，其他类型默认 1）
     */
    @Min(0)
    @Max(1)
    private Integer isVisible;

    /**
     * 是否缓存页面（0-否 1-是，默认 0）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer keepAlive = 0;

    /**
     * 启用状态（0-禁用 1-启用，默认 1）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    /**
     * 标记请求中是否显式传入父级菜单 ID 字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean parentPresent;

    /**
     * 标记请求中是否显式传入显示状态字段
     */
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
     *
     * @param value 待清理的文本
     * @return 清理后的文本，空串或 null 返回 null
     */
    private String clean(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

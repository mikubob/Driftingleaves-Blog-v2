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
import java.util.HashSet;
import java.util.Set;

/**
 * 菜单更新请求参数对象 - 用于后台全量更新菜单信息
 * 包含父级菜单、名称、类型、路由、组件、图标、权限、排序、可见性与缓存配置；修改菜单时需显式提交全部可空字段，menuCode 不支持在此修改
 */
@Data
@NoArgsConstructor
public class MenuUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 父级菜单 ID，为空表示顶级菜单
     */
    private Long parentId;

    /**
     * 菜单名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String menuName;

    /**
     * 菜单类型（D-目录，M-菜单，B-按钮）
     */
    @NotNull
    @Pattern(regexp = "D|M|B", message = "{validation.menuType}")
    private String menuType;

    /**
     * 前端路由名称，以字母开头，最多 64 位字母、数字或下划线
     */
    @Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,63}", message = "{validation.letterCode64}")
    private String routeName;

    /**
     * 前端路由路径，最多 255 个字符
     */
    @Size(max = 255)
    private String path;

    /**
     * 前端组件路径，最多 255 个字符
     */
    @Size(max = 255)
    private String component;

    /**
     * 菜单图标标识，最多 64 个字符
     */
    @Size(max = 64)
    private String icon;

    /**
     * 关联的权限 ID
     */
    private Long permissionId;

    /**
     * 排序权重
     */
    @NotNull
    private Integer sortOrder;

    /**
     * 是否显示（0-隐藏，1-显示）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer isVisible;

    /**
     * 是否缓存页面（0-否，1-是）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer keepAlive;

    /**
     * 请求中显式提交的可空字段名集合，用于区分漏传与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置父级 ID，并记录该字段已提交。
     *
     * @param value 请求传入的父级 ID
     */
    public void setParentId(Long value) {
        present.add("parentId");
        parentId = value;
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
        present.add("routeName");
        routeName = clean(value);
    }

    /**
     * 设置路由路径，空白内容按 null 处理。
     *
     * @param value 请求传入的路由路径
     */
    public void setPath(String value) {
        present.add("path");
        path = clean(value);
    }

    /**
     * 设置组件路径，空白内容按 null 处理。
     *
     * @param value 请求传入的组件路径
     */
    public void setComponent(String value) {
        present.add("component");
        component = clean(value);
    }

    /**
     * 设置图标，空白内容按 null 处理。
     *
     * @param value 请求传入的图标
     */
    public void setIcon(String value) {
        present.add("icon");
        icon = clean(value);
    }

    /**
     * 设置权限 ID，并记录该字段已提交。
     *
     * @param value 请求传入的权限 ID
     */
    public void setPermissionId(Long value) {
        present.add("permissionId");
        permissionId = value;
    }

    /**
     * 检查更新菜单时是否显式提交了全部可空字段，避免漏传后清空原值。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.menuReopen}")
    public boolean isCompleteReplace() {
        return present.size() == 6;
    }

    /**
     * 去掉路由、组件和图标字段的首尾空白，空白内容按清空处理。
     *
     * @param value 原始字段值
     * @return 清洗后的字符串，若为空白则返回 null
     */
    private String clean(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

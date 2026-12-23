package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.xuan.entity.base.AuditedEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 系统菜单实体类 - 表示管理后台的目录、页面与按钮树节点信息
 * 映射 sys_menu 表，包含节点层级、路由组件配置、图标与可见启用状态；写入时须校验父子类型约束及防止循环引用
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("sys_menu")
public class SysMenu extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，菜单ID
     */
    @TableId(value = "menu_id", type = IdType.AUTO)
    private Long menuId;

    /**
     * 父级菜单ID，根节点为 NULL；父节点类型必须为目录或页面
     */
    @TableField("parent_id")
    private Long parentId;

    /**
     * 唯一菜单编码，供前端渲染及授权配置识别
     */
    @TableField("menu_code")
    private String menuCode;

    /**
     * 菜单显示名称
     */
    @TableField("menu_name")
    private String menuName;

    /**
     * 菜单节点类型：D-目录，M-页面，B-按钮
     */
    @TableField("menu_type")
    private String menuType;

    /**
     * Vue 前端路由名称，目录和页面节点全局唯一，按钮节点为 NULL
     */
    @TableField("route_name")
    private String routeName;

    /**
     * 前端路由路径，非后端接口URL，按钮节点为 NULL
     */
    @TableField("path")
    private String path;

    /**
     * 前端组件注册键，仅允许从前端白名单组件中选择，按钮节点为 NULL
     */
    @TableField("component")
    private String component;

    /**
     * 菜单图标标识，由前端图标库解析渲染
     */
    @TableField("icon")
    private String icon;

    /**
     * 页面访问或按钮操作所需权限ID，关联 sys_permission.permission_id；目录节点可为 NULL
     */
    @TableField("permission_id")
    private Long permissionId;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 是否在导航栏显示：0-隐藏，1-显示；隐藏菜单不等于撤销对应接口权限
     */
    @TableField("is_visible")
    private Integer isVisible;

    /**
     * 是否缓存页面组件：0-否，1-是
     */
    @TableField("keep_alive")
    private Integer keepAlive;

    /**
     * 启用状态：0-禁用，1-启用；禁用目录时查询不返回其整棵子树
     */
    @TableField("status")
    private Integer status;
}

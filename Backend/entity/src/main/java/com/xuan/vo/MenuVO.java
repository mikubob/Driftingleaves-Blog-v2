package com.xuan.vo;

import com.xuan.entity.SysMenu;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台菜单视图对象 - 用于封装返回给前端的单个后台菜单基础字段数据
 * 仅返回菜单自身配置字段，不携带子节点，也不按本人访问权限条件筛选，适用于后台菜单管理与详情编辑场景。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class MenuVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 菜单 ID
     */
    private Long menuId;

    /**
     * 父级菜单 ID
     */
    private Long parentId;

    /**
     * 菜单编码
     */
    private String menuCode;

    /**
     * 菜单名称
     */
    private String menuName;

    /**
     * 菜单类型
     */
    private String menuType;

    /**
     * 前端路由名称
     */
    private String routeName;

    /**
     * 前端路由路径
     */
    private String path;

    /**
     * 前端页面组件路径
     */
    private String component;

    /**
     * 菜单图标
     */
    private String icon;

    /**
     * 关联权限 ID
     */
    private Long permissionId;

    /**
     * 排序权重
     */
    private Integer sortOrder;

    /**
     * 是否显示（0-隐藏，1-显示）
     */
    private Integer isVisible;

    /**
     * 是否缓存页面（0-否，1-是）
     */
    private Integer keepAlive;

    /**
     * 菜单启用状态
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 将菜单实体转换为后台菜单视图对象，仅复制响应模型声明的字段。
     *
     * @param row 菜单实体对象
     * @return 后台菜单视图对象，入参为空时返回 null
     */
    public static MenuVO from(SysMenu row) {
        if (row == null) {
            return null;
        }
        MenuVO result = new MenuVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

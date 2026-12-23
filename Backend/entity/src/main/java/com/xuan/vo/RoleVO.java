package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 角色详情视图对象 - 用于封装返回给前端的角色基础资料与授权集合数据
 * 包含角色属性、数据范围及全部关联的权限与菜单 ID 列表（禁用的关联也会保留，ID 从小到大排序），适用于后台角色管理与授权编辑场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoleVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 角色ID
     */
    private Long roleId;

    /**
     * 角色编码
     */
    private String roleCode;

    /**
     * 角色名称
     */
    private String roleName;

    /**
     * 角色描述
     */
    private String description;

    /**
     * 数据权限范围
     */
    private String dataScope;

    /**
     * 启用状态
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
     * 关联的权限ID列表（按ID升序排列，含禁用项）
     */
    private List<Long> permissionIds;

    /**
     * 关联的菜单ID列表（按ID升序排列，含禁用项）
     */
    private List<Long> menuIds;
}

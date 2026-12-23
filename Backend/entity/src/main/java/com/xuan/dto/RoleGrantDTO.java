package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;

/**
 * 角色授权请求参数对象 - 用于后台为角色全量配置权限与菜单
 * 包含权限 ID 列表和菜单 ID 列表，两者一起整体替换，任意一组存在重复或非法项时全部拒绝
 */
@Data
@NoArgsConstructor
public class RoleGrantDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 授予角色的权限 ID 列表，最多 1000 项，元素不可为 null 且不可重复
     */
    @NotNull
    @Size(max = 1000)
    private List<@NotNull Long> permissionIds;

    /**
     * 授予角色的菜单 ID 列表，最多 1000 项，元素不可为 null 且不可重复
     */
    @NotNull
    @Size(max = 1000)
    private List<@NotNull Long> menuIds;

    /**
     * 检查授权列表，权限 ID 和菜单 ID 在各自列表中不能重复。
     *
     * @return 各列表内的 ID 是否没有重复
     */
    @AssertTrue(message = "{validation.duplicateGrants}")
    public boolean isUnique() {
        return (permissionIds == null || new HashSet<>(permissionIds).size() == permissionIds.size())
                && (menuIds == null || new HashSet<>(menuIds).size() == menuIds.size());
    }
}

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
 * 用户角色分配请求参数对象 - 用于后台全量替换指定用户的角色集合
 * 包含角色 ID 列表，传空数组表示清空用户全部角色，列表元素不可为 null 且不允许重复
 */
@Data
@NoArgsConstructor
public class UserRolesDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 分配给用户的角色 ID 列表，最多 100 项，元素不可为 null 且不可重复
     */
    @NotNull
    @Size(max = 100)
    private List<@NotNull Long> roleIds;

    /**
     * 检查提交的角色 ID 是否重复。
     *
     * @return 各列表内的 ID 是否没有重复
     */
    @AssertTrue(message = "{validation.duplicateRoles}")
    public boolean isUnique() {
        return roleIds == null || new HashSet<>(roleIds).size() == roleIds.size();
    }
}

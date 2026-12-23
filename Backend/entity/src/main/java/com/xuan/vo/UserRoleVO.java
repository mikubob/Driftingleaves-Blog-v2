package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户角色概要视图对象 - 用于封装返回给前端的用户已分配角色精简数据
 * 仅返回详情展示所需的角色 ID、编码、名称和状态，适用于后台用户列表及用户详情页角色标签展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserRoleVO implements Serializable {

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
     * 角色启用状态
     */
    private Integer status;
}

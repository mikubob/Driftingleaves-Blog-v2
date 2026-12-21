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
 * 角色没有权重继承，谁有哪项权限要明确授权。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("sys_role")
public class SysRole extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 角色ID
    @TableId(value = "role_id", type = IdType.AUTO)
    private Long roleId;

    // 稳定角色码，不带ROLE_前缀
    @TableField("role_code")
    private String roleCode;

    // 角色显示名称
    @TableField("role_name")
    private String roleName;

    // 角色说明
    @TableField("description")
    private String description;

    // ALL全部、SELF本人；只合并授予当前这项权限的角色范围
    @TableField("data_scope")
    private String dataScope;

    // 0禁用 1启用
    @TableField("status")
    private Integer status;
}

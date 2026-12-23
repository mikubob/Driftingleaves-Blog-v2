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
 * 系统角色实体类 - 表示系统中的访问控制角色信息
 * 映射 sys_role 表，包含角色编码、数据范围与启用状态；角色之间不存在权重隐式继承，权限须逐项显式授予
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

    /**
     * 主键，角色ID
     */
    @TableId(value = "role_id", type = IdType.AUTO)
    private Long roleId;

    /**
     * 稳定角色编码，全局唯一，不带 ROLE_ 前缀
     */
    @TableField("role_code")
    private String roleCode;

    /**
     * 角色显示名称
     */
    @TableField("role_name")
    private String roleName;

    /**
     * 角色用途说明
     */
    @TableField("description")
    private String description;

    /**
     * 数据权限范围：ALL-全部数据，SELF-仅本人数据；鉴权时仅合并授予当前权限的角色范围
     */
    @TableField("data_scope")
    private String dataScope;

    /**
     * 启用状态：0-禁用，1-启用
     */
    @TableField("status")
    private Integer status;
}

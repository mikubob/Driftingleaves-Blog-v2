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
 * 系统权限实体类 - 表示系统中的接口与操作权限字典信息
 * 映射 sys_permission 表，独立维护后端鉴权所需的权限编码与启用状态；前端菜单是否存在或可见均不能替代后端权限校验
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("sys_permission")
public class SysPermission extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，权限ID
     */
    @TableId(value = "permission_id", type = IdType.AUTO)
    private Long permissionId;

    /**
     * 权限编码，按“模块:资源:动作”命名，供后端注解和鉴权逻辑使用，多个接口可共用
     */
    @TableField("permission_code")
    private String permissionCode;

    /**
     * 权限显示名称
     */
    @TableField("permission_name")
    private String permissionName;

    /**
     * 所属业务模块，如 admin、blog、sys
     */
    @TableField("module")
    private String module;

    /**
     * 权限用途及使用说明
     */
    @TableField("description")
    private String description;

    /**
     * 启用状态：0-禁用，1-启用
     */
    @TableField("status")
    private Integer status;
}

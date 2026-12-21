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
 * 接口权限单独保存，菜单存不存在、看不看得见都不能代替权限检查。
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

    // 权限ID
    @TableId(value = "permission_id", type = IdType.AUTO)
    private Long permissionId;

    // 按“模块:资源:动作”命名，后端注解和权限检查使用，多个接口可以共用
    @TableField("permission_code")
    private String permissionCode;

    // 权限显示名称
    @TableField("permission_name")
    private String permissionName;

    // 所属业务模块，如admin、blog、sys
    @TableField("module")
    private String module;

    // 权限用途及使用说明
    @TableField("description")
    private String description;

    // 0禁用 1启用
    @TableField("status")
    private Integer status;
}

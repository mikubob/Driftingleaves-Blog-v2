package com.xuan.entity.base;

import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 审计实体基类 - 表示包含创建与更新时间的公共审计信息
 * 仅供同时具备创建时间和更新时间字段的数据表继承使用，时间戳统一由数据库自动维护
 */
@Data
@SuperBuilder
@NoArgsConstructor
public abstract class AuditedEntity implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 首次写入时间，由数据库自动填充
     */
    @TableField("create_time")
    private LocalDateTime createTime;

    /**
     * 最近修改时间，记录更新时由数据库自动维护
     */
    @TableField("update_time")
    private LocalDateTime updateTime;
}

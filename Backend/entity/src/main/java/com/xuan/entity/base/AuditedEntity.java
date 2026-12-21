package com.xuan.entity.base;

import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 仅供同时有创建、更新时间的表使用，时间由数据库维护。 */
@Data
@SuperBuilder
@NoArgsConstructor
public abstract class AuditedEntity implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 首次写入时间。 */
    @TableField("create_time")
    private LocalDateTime createTime;

    /** 最近修改时间。 */
    @TableField("update_time")
    private LocalDateTime updateTime;
}

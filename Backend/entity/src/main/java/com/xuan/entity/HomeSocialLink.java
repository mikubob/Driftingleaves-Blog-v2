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
 * 主页社交链接实体类 - 表示站点主页展示的社交媒体链接信息
 * 映射 home_social_link 表，包含社交平台名称、图标、目标地址与展示顺序，停用后保留配置且与第三方登录配置无关
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("home_social_link")
public class HomeSocialLink extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，社交链接ID
     */
    @TableId(value = "social_id", type = IdType.AUTO)
    private Long socialId;

    /**
     * 社交平台或链接名称
     */
    @TableField("name")
    private String name;

    /**
     * 图标URL或前端白名单图标键，不存放任意 HTML 代码
     */
    @TableField("icon")
    private String icon;

    /**
     * 社交链接目标地址，写入前由应用校验允许的协议类型
     */
    @TableField("url")
    private String url;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 展示状态：0-隐藏，1-展示
     */
    @TableField("status")
    private Integer status;
}

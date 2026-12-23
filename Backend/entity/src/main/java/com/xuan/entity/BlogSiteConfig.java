package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 站点配置实体类 - 表示博客系统的站点展示与业务开关配置信息
 * 映射 blog_site_config 表，以键值对形式保存非敏感配置；禁止存放数据库、邮件服务或对象存储密钥等敏感凭据
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_site_config")
public class BlogSiteConfig implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，唯一配置键，如 site、comment
     */
    @TableId(value = "config_key", type = IdType.INPUT)
    private String configKey;

    /**
     * 配置内容，按原始 JSON 文本保存，具体结构由应用层解析校验
     */
    @TableField("config_value")
    private String configValue;

    /**
     * 配置项用途说明
     */
    @TableField("description")
    private String description;

    /**
     * 是否公开可见：0-仅后台可见，1-允许返回前台；只有明确标记为 1 的配置才能下发给前台
     */
    @TableField("is_public")
    private Integer isPublic;

    /**
     * 最后更新时间，记录修改时由数据库自动更新，应用层无需赋值
     */
    @TableField("update_time")
    private LocalDateTime updateTime;
}

package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 系统配置视图对象 - 用于封装返回给前端的系统配置项数据
 * 包含配置键、结构化 JSON 配置值、配置描述、公开标记及更新时间，配置值以 JSON 对象返回而非字符串文本，适用于前后台系统配置查询与管理场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConfigVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 配置键
     */
    private String configKey;

    /**
     * 配置值（JSON 对象结构）
     */
    private Map<String, Object> configValue;

    /**
     * 配置描述
     */
    private String description;

    /**
     * 是否公开（0-私有，1-公开）
     */
    private Integer isPublic;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}

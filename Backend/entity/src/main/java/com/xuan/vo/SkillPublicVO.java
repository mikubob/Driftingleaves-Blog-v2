package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开简历技能视图对象 - 用于封装返回给前端的简历页技能展示数据
 * 包含技能名称、图标、说明及排序权重，适用于前台个人简历页技能栈展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 技能ID
     */
    private Long skillId;

    /**
     * 技能名称
     */
    private String name;

    /**
     * 技能说明描述
     */
    private String description;

    /**
     * 技能图标标识或地址
     */
    private String icon;

    /**
     * 排序权重
     */
    private Integer sortOrder;
}

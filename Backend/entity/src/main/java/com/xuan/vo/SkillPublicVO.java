package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 简历页展示的技能名称、图标、说明和排序信息。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 技能ID
    private Long skillId;

    // 名称
    private String name;

    // 描述
    private String description;

    // 图标
    private String icon;

    // 排序权重
    private Integer sortOrder;
}

package com.xuan.vo;

import com.xuan.entity.CvSkill;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台简历技能视图对象 - 用于封装返回给前端的管理端个人技能配置数据
 * 包含技能名称、描述、图标、排序权重、状态及审计时间，适用于后台简历技能列表与编辑场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillAdminVO implements Serializable {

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
     * 技能描述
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

    /**
     * 启用状态
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 从简历技能实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 简历技能实体对象
     * @return 后台简历技能视图对象，入参为空时返回 null
     */
    public static SkillAdminVO from(CvSkill row) {
        if (row == null) {
            return null;
        }
        SkillAdminVO result = new SkillAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

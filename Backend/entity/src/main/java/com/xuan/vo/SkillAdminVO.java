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

/** 后台技能。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 技能ID */
    private Long skillId;

    /** 名称 */
    private String name;

    /** 描述 */
    private String description;

    /** 图标 */
    private String icon;

    /** 排序权重 */
    private Integer sortOrder;

    /** 状态 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static SkillAdminVO from(CvSkill row) {
        if (row == null) {
            return null;
        }
        SkillAdminVO result = new SkillAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

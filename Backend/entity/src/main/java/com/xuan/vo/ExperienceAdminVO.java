package com.xuan.vo;

import com.xuan.entity.CvExperience;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 后台经历。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExperienceAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 经历ID */
    private Long experienceId;

    /** 经历类型 0-工作 1-项目 2-教育 */
    private Integer experienceType;

    /** 标题 */
    private String title;

    /** 副标题 */
    private String subtitle;

    /** 网站图标URL */
    private String logoUrl;

    /** 内容 */
    private String content;

    /** 开始日期 */
    private LocalDate startDate;

    /** 结束日期 */
    private LocalDate endDate;

    /** 排序权重 */
    private Integer sortOrder;

    /** 状态 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static ExperienceAdminVO from(CvExperience row) {
        if (row == null) {
            return null;
        }
        ExperienceAdminVO result = new ExperienceAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

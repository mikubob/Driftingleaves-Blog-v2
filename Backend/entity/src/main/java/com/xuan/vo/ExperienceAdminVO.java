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

/**
 * 后台简历经历视图对象 - 用于封装返回给前端的后台简历经历管理数据
 * 包含经历类型、标题、副标题、图标、正文内容、起止日期、排序权重、展示状态及维护时间，适用于后台简历经历列表与编辑场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExperienceAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 经历 ID
     */
    private Long experienceId;

    /**
     * 经历类型（0-工作，1-项目，2-教育）
     */
    private Integer experienceType;

    /**
     * 标题
     */
    private String title;

    /**
     * 副标题
     */
    private String subtitle;

    /**
     * 机构或项目图标 URL
     */
    private String logoUrl;

    /**
     * 经历正文内容
     */
    private String content;

    /**
     * 开始日期
     */
    private LocalDate startDate;

    /**
     * 结束日期
     */
    private LocalDate endDate;

    /**
     * 排序权重
     */
    private Integer sortOrder;

    /**
     * 展示状态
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
     * 将简历经历实体转换为后台经历视图对象，仅复制响应模型声明的字段。
     *
     * @param row 简历经历实体对象
     * @return 后台简历经历视图对象，入参为空时返回 null
     */
    public static ExperienceAdminVO from(CvExperience row) {
        if (row == null) {
            return null;
        }
        ExperienceAdminVO result = new ExperienceAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

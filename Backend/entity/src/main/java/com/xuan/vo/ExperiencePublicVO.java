package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * 公开简历经历视图对象 - 用于封装返回给前端的前台公开简历经历数据
 * 包含经历类型、标题、图标、起止日期、排序权重及安全清理后的 HTML 正文，适用于前台关于页或简历页展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExperiencePublicVO implements Serializable {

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
     * 安全清理后的 HTML 正文内容
     */
    private String htmlContent;
}

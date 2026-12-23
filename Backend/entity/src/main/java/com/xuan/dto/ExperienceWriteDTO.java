package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * 个人经历写入请求参数对象 - 封装新增与全量更新经历共用的资料字段
 * 包含经历类型、标题、副标题、图标、正文内容、起止日期及排序权重；创建与全量替换均须显式传入全部 8 个字段，可空字段传 null 表示清空，状态不随资料修改，适用于后台经历新增基类及编辑接口
 */
@Data
@NoArgsConstructor
public class ExperienceWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 经历类型（0-工作 1-项目 2-教育）
     */
    @NotNull
    @Min(0)
    @Max(2)
    private Integer experienceType;

    /**
     * 经历标题（长度 1-200 位）
     */
    @NotNull
    @Size(min = 1, max = 200)
    private String title;

    /**
     * 副标题（可选，长度 1-200 位，传 null 清空）
     */
    @Size(min = 1, max = 200)
    private String subtitle;

    /**
     * 标志图标 URL（可选，长度 1-2048 位，传 null 清空）
     */
    @Size(min = 1, max = 2048)
    private String logoUrl;

    /**
     * 经历正文内容（长度 1-65535 字符且 UTF-8 字节数不超过 65535）
     */
    @NotNull
    @Size(min = 1, max = 65535)
    private String content;

    /**
     * 开始日期（年份范围 1000-9999）
     */
    @NotNull
    private LocalDate startDate;

    /**
     * 结束日期（可选，年份范围 1000-9999 且不早于开始日期，传 null 表示至今）
     */
    private LocalDate endDate;

    /**
     * 排序权重
     */
    @NotNull
    private Integer sortOrder;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传和传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置经历类型，并记录该字段已提交。
     *
     * @param value 请求传入的经历类型
     */
    public void setExperienceType(Integer value) {
        present.add("experienceType");
        experienceType = value;
    }

    /**
     * 设置标题，去掉首尾空白。
     *
     * @param value 请求传入的标题
     */
    public void setTitle(String value) {
        present.add("title");
        title = value == null ? null : value.strip();
    }

    /**
     * 设置副标题，去掉首尾空白。
     *
     * @param value 请求传入的副标题
     */
    public void setSubtitle(String value) {
        present.add("subtitle");
        subtitle = value == null ? null : value.strip();
    }

    /**
     * 设置标志图片地址，去掉首尾空白。
     *
     * @param value 请求传入的标志图片地址
     */
    public void setLogoUrl(String value) {
        present.add("logoUrl");
        logoUrl = value == null ? null : value.strip();
    }

    /**
     * 设置正文，去掉首尾空白。
     *
     * @param value 请求传入的正文
     */
    public void setContent(String value) {
        present.add("content");
        content = value == null ? null : value.strip();
    }

    /**
     * 设置开始日期，并记录该字段已提交。
     *
     * @param value 请求传入的开始日期
     */
    public void setStartDate(LocalDate value) {
        present.add("startDate");
        startDate = value;
    }

    /**
     * 设置结束日期，并记录该字段已提交。
     *
     * @param value 请求传入的结束日期
     */
    public void setEndDate(LocalDate value) {
        present.add("endDate");
        endDate = value;
    }

    /**
     * 设置排序权重，并记录该字段已提交。
     *
     * @param value 请求传入的排序权重
     */
    public void setSortOrder(Integer value) {
        present.add("sortOrder");
        sortOrder = value;
    }

    /**
     * 创建和替换都必须提供可空字段，防止漏传被当作清空。
     *
     * @return 所需字段是否已显式提交
     */
    @AssertTrue(message = "{validation.formReopen}")
    public boolean isComplete() {
        return present.size() == 8;
    }

    /**
     * DATE 不能越过数据库范围，正文按 UTF-8 字节数限制。
     *
     * @return 经历内容和日期是否符合约束
     */
    @AssertTrue(message = "{validation.experienceDatesAndContent}")
    public boolean isValidContent() {
        return (startDate == null || startDate.getYear() >= 1000 && startDate.getYear() <= 9999)
                && (endDate == null || endDate.getYear() >= 1000 && endDate.getYear() <= 9999
                && (startDate == null || !endDate.isBefore(startDate)))
                && (content == null || content.getBytes(StandardCharsets.UTF_8).length <= 65535);
    }
}

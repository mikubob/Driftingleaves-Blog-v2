package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.Default;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 创建文章可以用默认值，完整修改时所有字段都要填；Markdown 原文不去空白。
 */
@Data
@NoArgsConstructor
public class ArticleWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 完整替换时，公共字段的校验也要执行。
     */
    public interface Replace extends Default {

    }

    // 标题
    @NotNull
    @TextLength(min = 1, max = 200)
    private String title;

    // URL别名
    @NotNull
    @Size(max = 200)
    @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*", message = "{validation.slug}")
    private String slug;

    // 摘要
    @NotNull
    @TextLength(max = 500)
    private String summary = "";

    // 分类ID
    private Long categoryId;

    // 封面图URL
    @TextLength(max = 2048)
    private String coverUrl;

    // 文章类型 1-原创 2-转载 3-翻译
    @NotNull
    @Min(1)
    @Max(3)
    private Integer articleType = 1;

    // 原文链接
    @TextLength(max = 2048)
    private String originalUrl;

    // 可见性 1-公开 2-私密
    @NotNull
    @Min(1)
    @Max(2)
    private Integer visibility = 1;

    // 是否置顶 0-否 1-是
    @NotNull
    @Min(0)
    @Max(1)
    private Integer isTop = 0;

    // 是否允许评论 0-否 1-是
    @NotNull
    @Min(0)
    @Max(1)
    private Integer allowComment = 1;

    // Markdown正文内容
    @NotNull
    private String markdownContent;

    // 标签ID列表
    @NotNull
    @Size(max = 20)
    private List<@NotNull Long> tagIds = List.of();

    /** 请求中显式提交的字段名，用于区分漏传和传入 null。 */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置标题，去掉首尾空白。
     *
     * @param value 请求传入的标题
     */
    public void setTitle(String value) {
        title = value == null ? null : value.strip();
    }

    /**
     * 设置网址别名，去掉首尾空白。
     *
     * @param value 请求传入的网址别名
     */
    public void setSlug(String value) {
        slug = value == null ? null : value.strip();
    }

    /**
     * 设置摘要，去掉首尾空白。
     *
     * @param value 请求传入的摘要
     */
    public void setSummary(String value) {
        present.add("summary");
        summary = value == null ? null : value.strip();
    }

    /**
     * 设置分类 ID，并记录该字段已提交。
     *
     * @param value 请求传入的分类 ID
     */
    public void setCategoryId(Long value) {
        present.add("categoryId");
        categoryId = value;
    }

    /**
     * 设置封面地址，空白内容按 null 处理。
     *
     * @param value 请求传入的封面地址
     */
    public void setCoverUrl(String value) {
        present.add("coverUrl");
        coverUrl = clean(value);
    }

    /**
     * 设置文章来源类型，并记录该字段已提交。
     *
     * @param value 请求传入的文章来源类型
     */
    public void setArticleType(Integer value) {
        present.add("articleType");
        articleType = value;
    }

    /**
     * 设置原文地址，空白内容按 null 处理。
     *
     * @param value 请求传入的原文地址
     */
    public void setOriginalUrl(String value) {
        present.add("originalUrl");
        originalUrl = clean(value);
    }

    /**
     * 设置可见范围，并记录该字段已提交。
     *
     * @param value 请求传入的可见范围
     */
    public void setVisibility(Integer value) {
        present.add("visibility");
        visibility = value;
    }

    /**
     * 设置置顶标记，并记录该字段已提交。
     *
     * @param value 请求传入的置顶标记
     */
    public void setIsTop(Integer value) {
        present.add("isTop");
        isTop = value;
    }

    /**
     * 设置评论开关，并记录该字段已提交。
     *
     * @param value 请求传入的评论开关
     */
    public void setAllowComment(Integer value) {
        present.add("allowComment");
        allowComment = value;
    }

    /**
     * 设置Markdown 原文，保留原始空白。
     *
     * @param value 请求传入的Markdown 原文
     */
    public void setMarkdownContent(String value) {
        markdownContent = value;
    }

    /**
     * 设置标签 ID 列表，并记录该字段已提交。
     *
     * @param value 请求传入的标签 ID 列表
     */
    public void setTagIds(List<Long> value) {
        present.add("tagIds");
        tagIds = value;
    }

    /**
     * PUT 的默认字段和可空字段也要传，避免漏传后悄悄覆盖原资料。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(groups = Replace.class, message = "{validation.formReopen}")
    public boolean isCompleteReplace() {
        return present.size() == 9;
    }

    /**
     * 标签不能重复；没传和传 null 由字段上的校验处理。
     *
     * @return 标签列表中是否没有重复项
     */
    @AssertTrue(message = "{validation.duplicateTags}")
    public boolean isUniqueTags() {
        return tagIds == null || new HashSet<>(tagIds).size() == tagIds.size();
    }

    /**
     * 去掉可空文本的首尾空白，空白内容按清空处理。
     */
    private String clean(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

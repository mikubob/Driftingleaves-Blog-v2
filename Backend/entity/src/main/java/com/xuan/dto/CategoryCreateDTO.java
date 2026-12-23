package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 创建分类请求参数对象 - 封装后台新建文章分类的提交参数
 * 包含分类名称、URL 别名、描述、排序权重及启用状态，排序权重默认 0、状态默认启用，适用于后台新增分类接口
 */
@Data
@NoArgsConstructor
public class CategoryCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 分类名称（长度 1-64 位）
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String categoryName;

    /**
     * URL 别名（仅允许字母、数字与单连字符，最长 100 位）
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*", message = "{validation.slug}")
    @Size(max = 100)
    private String slug;

    /**
     * 分类描述（可选，最长 255 位）
     */
    @Size(max = 255)
    private String description;

    /**
     * 排序权重（默认 0）
     */
    @NotNull
    private Integer sortOrder = 0;

    /**
     * 启用状态（0-禁用 1-启用，默认 1）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    /**
     * 设置分类名称，去掉首尾空白。
     *
     * @param value 请求传入的分类名称
     */
    public void setCategoryName(String value) {
        categoryName = value == null ? null : value.strip();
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
     * 设置描述，空白内容按 null 处理。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }
}

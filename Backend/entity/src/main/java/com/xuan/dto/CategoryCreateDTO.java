package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 新建分类时只收这些字段，没填排序和状态就用默认值。
 */
@Data
@NoArgsConstructor
public class CategoryCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 分类名称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String categoryName;

    // URL别名
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*", message = "{validation.slug}")
    @TextLength(max = 100)
    private String slug;

    // 描述
    @TextLength(max = 255)
    private String description;

    // 排序权重
    @NotNull
    private Integer sortOrder = 0;

    // 状态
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

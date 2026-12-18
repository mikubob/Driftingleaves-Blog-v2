package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;

/**
 * 修改分类要把资料填全，description 可以清空但不能漏传，展示状态单独批量修改。
 */
@Data
@NoArgsConstructor
public class CategoryUpdateDTO implements Serializable {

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
    private Integer sortOrder;

    // 是否传入描述
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean descriptionPresent;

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
        descriptionPresent = true;
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 检查是否提交了分类描述，显式传空可清除原值。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.descriptionReopen}")
    public boolean isCompleteReplace() {
        return descriptionPresent;
    }
}

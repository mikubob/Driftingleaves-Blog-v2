package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;

/**
 * 更新分类请求参数对象 - 封装后台全量修改文章分类资料的提交参数
 * 包含分类名称、URL 别名、描述及排序权重，description 可显式传空清空但不可漏传，展示状态由批量状态接口单独修改，适用于后台更新分类接口
 */
@Data
@NoArgsConstructor
public class CategoryUpdateDTO implements Serializable {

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
     * 分类描述（可传空清空，最长 255 位）
     */
    @Size(max = 255)
    private String description;

    /**
     * 排序权重
     */
    @NotNull
    private Integer sortOrder;

    /**
     * 标记请求中是否显式传入分类描述字段
     */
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

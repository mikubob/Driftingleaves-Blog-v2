package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 标签写入请求参数对象 - 用于后台创建和更新文章标签
 * 包含标签名称与 URL 访问别名两个必填字段，提交时均自动去除首尾空白
 */
@Data
@NoArgsConstructor
public class TagWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 标签名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String tagName;

    /**
     * URL 访问别名（Slug），字母数字与连字符组合，最多 100 个字符
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*", message = "{validation.slug}")
    @Size(max = 100)
    private String slug;

    /**
     * 设置标签名称，去掉首尾空白。
     *
     * @param value 请求传入的标签名称
     */
    public void setTagName(String value) {
        tagName = value == null ? null : value.strip();
    }

    /**
     * 设置网址别名，去掉首尾空白。
     *
     * @param value 请求传入的网址别名
     */
    public void setSlug(String value) {
        slug = value == null ? null : value.strip();
    }
}

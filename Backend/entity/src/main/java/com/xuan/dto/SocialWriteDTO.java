package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * 社交链接写入请求参数对象 - 用于创建和更新社交链接资料的共用请求体
 * 包含社交平台名称、图标地址、跳转链接与排序权重；可空字段显式传 null 表示清空，状态不随资料更新修改
 */
@Data
@NoArgsConstructor
public class SocialWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 社交平台或链接名称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String name;

    /**
     * 图标地址或标识，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String icon;

    /**
     * 社交主页跳转链接地址，长度 1-2048 个字符
     */
    @NotNull
    @Size(min = 1, max = 2048)
    private String url;

    /**
     * 排序权重
     */
    @NotNull
    private Integer sortOrder;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置名称，去掉首尾空白。
     *
     * @param value 请求传入的名称
     */
    public void setName(String value) {
        present.add("name");
        name = value == null ? null : value.strip();
    }

    /**
     * 设置图标，去掉首尾空白。
     *
     * @param value 请求传入的图标
     */
    public void setIcon(String value) {
        present.add("icon");
        icon = value == null ? null : value.strip();
    }

    /**
     * 设置链接地址，去掉首尾空白。
     *
     * @param value 请求传入的链接地址
     */
    public void setUrl(String value) {
        present.add("url");
        url = value == null ? null : value.strip();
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
        return present.size() == 4;
    }
}

package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * 创建和修改共用资料字段，可空字段用null清空；状态不随资料修改。
 */
@Data
@SuperBuilder
@NoArgsConstructor
public class SocialWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 名称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String name;

    // 图标
    @TextLength(min = 1, max = 2048)
    private String icon;

    // 链接地址
    @NotNull
    @TextLength(min = 1, max = 2048)
    private String url;

    // 排序权重
    @NotNull
    private Integer sortOrder;

    /** 请求中显式提交的字段名，用于区分漏传和传入 null。 */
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

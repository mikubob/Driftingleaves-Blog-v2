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
import java.util.HashSet;
import java.util.Set;

/**
 * 页面浏览采集请求参数对象 - 用于上报前台页面访问统计数据
 * 仅接收访客指纹、站点编码、页面路径、页面标题、来源页及关联文章 ID 等统计字段，用户账号、IP、UA 与访问时间由服务端确认；可空字段也须显式提交
 */
@Data
@NoArgsConstructor
public class PageViewCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 访客指纹标识，16-150 位字母、数字或连字符
     */
    @NotNull @Pattern(regexp = "[A-Za-z0-9-]{16,150}", message = "{validation.visitorRefresh}")
    private String fingerprint;

    /**
     * 站点编码（home、blog 或 cv）
     */
    @NotNull @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

    /**
     * 被访问的页面路径，长度 1-2048 个字符
     */
    @NotNull @Size(min = 1, max = 2048)
    private String pagePath;

    /**
     * 页面标题，长度 1-200 个字符
     */
    @Size(min = 1, max = 200)
    private String pageTitle;

    /**
     * 访问来源页面地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String referer;

    /**
     * 关联的文章 ID，非文章详情页可传 null
     */
    private Long articleId;

    /**
     * 请求中显式提交的字段名集合，用于区分未提供字段与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置访客指纹，去掉首尾空白。
     *
     * @param value 请求传入的访客指纹
     */
    public void setFingerprint(String value) {
        present.add("fingerprint");
        fingerprint = value == null ? null : value.strip();
    }

    /**
     * 设置站点代码，去掉首尾空白。
     *
     * @param value 请求传入的站点代码
     */
    public void setSiteCode(String value) {
        present.add("siteCode");
        siteCode = value == null ? null : value.strip();
    }

    /**
     * 设置页面路径，去掉首尾空白。
     *
     * @param value 请求传入的页面路径
     */
    public void setPagePath(String value) {
        present.add("pagePath");
        pagePath = value == null ? null : value.strip();
    }

    /**
     * 设置页面标题，去掉首尾空白。
     *
     * @param value 请求传入的页面标题
     */
    public void setPageTitle(String value) {
        present.add("pageTitle");
        pageTitle = value == null ? null : value.strip();
    }

    /**
     * 设置访问来源，去掉首尾空白。
     *
     * @param value 请求传入的访问来源
     */
    public void setReferer(String value) {
        present.add("referer");
        referer = value == null ? null : value.strip();
    }

    /**
     * 设置文章 ID，并记录该字段已提交。
     *
     * @param value 请求传入的文章 ID
     */
    public void setArticleId(Long value) {
        present.add("articleId");
        articleId = value;
    }

    /**
     * 可空字段必须显式出现。
     *
     * @return 所需字段是否已显式提交
     */
    @AssertTrue(message = "{validation.formRefresh}")
    public boolean isComplete() {
        return present.size() == 6;
    }
}

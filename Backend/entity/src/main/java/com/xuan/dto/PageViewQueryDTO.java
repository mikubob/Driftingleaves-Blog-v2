package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 页面浏览明细查询请求参数对象 - 用于后台分页筛选访问明细记录
 * 继承通用分页查询条件，支持按访客、用户、文章、站点、页面路径、来源页及左闭右开时间区间 [begin, end) 筛选，页面路径不接受查询参数与 fragment
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class PageViewQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 访客 ID
     */
    private String visitorId;

    /**
     * 访问用户 ID
     */
    private String userId;

    /**
     * 关联文章 ID
     */
    private String articleId;

    /**
     * 站点编码（home、blog 或 cv）
     */
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

    /**
     * 页面路径，长度 1-2048 个字符，不含查询参数与 fragment
     */
    @Size(min = 1, max = 2048)
    private String pagePath;

    /**
     * 来源页面地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String referer;

    /**
     * 查询开始时间（含）
     */
    private String begin;

    /**
     * 查询结束时间（不含）
     */
    private String end;
}

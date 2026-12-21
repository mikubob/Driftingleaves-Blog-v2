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
 * 明细筛选时间为[begin,end)，路径不接受查询参数与fragment。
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

    // 访客ID
    private String visitorId;

    // 用户ID
    private String userId;

    // 文章ID
    private String articleId;

    // 站点编码
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

    // 页面路径
    @Size(min = 1, max = 2048)
    private String pagePath;

    // 来源页
    @Size(min = 1, max = 2048)
    private String referer;

    // 开始时间
    private String begin;

    // 结束时间
    private String end;
}

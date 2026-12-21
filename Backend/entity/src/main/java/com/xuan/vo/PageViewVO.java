package com.xuan.vo;

import com.xuan.entity.BlogPageView;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 后台访问明细。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageViewVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 浏览记录ID */
    private Long viewId;

    /** 访客ID */
    private Long visitorId;

    /** 用户ID */
    private Long userId;

    /** 文章ID */
    private Long articleId;

    /** 站点编码 */
    private String siteCode;

    /** 页面路径 */
    private String pagePath;

    /** 页面标题 */
    private String pageTitle;

    /** 来源页面 */
    private String referer;

    /** IP地址 */
    private String ipAddress;

    /** User-Agent */
    private String userAgent;

    /** 浏览时间 */
    private LocalDateTime viewTime;

    /** 仅复制响应模型声明的字段。 */
    public static PageViewVO from(BlogPageView row) {
        if (row == null) {
            return null;
        }
        PageViewVO result = new PageViewVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

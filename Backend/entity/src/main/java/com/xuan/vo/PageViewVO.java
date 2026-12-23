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

/**
 * 后台页面访问明细视图对象 - 用于封装返回给前端的站点页面访问记录数据
 * 包含访客与用户标识、访问页面路径、来源页面、IP 地址、User-Agent 及浏览时间，适用于后台访问明细查询场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageViewVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 浏览记录ID
     */
    private Long viewId;

    /**
     * 访客ID
     */
    private Long visitorId;

    /**
     * 登录用户ID（未登录访客为空）
     */
    private Long userId;

    /**
     * 访问的文章ID（非文章页为空）
     */
    private Long articleId;

    /**
     * 站点编码
     */
    private String siteCode;

    /**
     * 页面访问路径
     */
    private String pagePath;

    /**
     * 页面标题
     */
    private String pageTitle;

    /**
     * 来源页面地址
     */
    private String referer;

    /**
     * 访问者IP地址
     */
    private String ipAddress;

    /**
     * 客户端 User-Agent
     */
    private String userAgent;

    /**
     * 浏览时间
     */
    private LocalDateTime viewTime;

    /**
     * 从页面浏览实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 页面浏览实体对象
     * @return 页面访问明细视图对象，入参为空时返回 null
     */
    public static PageViewVO from(BlogPageView row) {
        if (row == null) {
            return null;
        }
        PageViewVO result = new PageViewVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}

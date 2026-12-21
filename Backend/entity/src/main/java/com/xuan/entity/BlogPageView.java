package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 记录单次页面访问，用户身份、IP 和访问时间由服务端确定。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_page_view")
public class BlogPageView implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 浏览记录ID
    @TableId(value = "view_id", type = IdType.AUTO)
    private Long viewId;

    // 访客ID
    @TableField("visitor_id")
    private Long visitorId;

    // 用户ID
    @TableField("user_id")
    private Long userId;

    // 文章ID
    @TableField("article_id")
    private Long articleId;

    // 站点编码
    @TableField("site_code")
    private String siteCode;

    // 页面路径
    @TableField("page_path")
    private String pagePath;

    // 页面标题
    @TableField("page_title")
    private String pageTitle;

    // 来源页面
    @TableField("referer")
    private String referer;

    // IP地址
    @TableField("ip_address")
    private String ipAddress;

    // User-Agent
    @TableField("user_agent")
    private String userAgent;

    // 浏览时间
    @TableField("view_time")
    private LocalDateTime viewTime;
}

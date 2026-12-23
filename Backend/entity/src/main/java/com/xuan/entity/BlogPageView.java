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
 * 页面浏览记录实体类 - 表示站点单次页面访问明细信息
 * 映射 blog_page_view 表，用于支撑站点访问趋势、访客轨迹与文章排行统计；用户身份、IP 和访问时间统一由服务端确定
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_page_view")
public class BlogPageView implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，浏览记录ID
     */
    @TableId(value = "view_id", type = IdType.AUTO)
    private Long viewId;

    /**
     * 匿名访客统计ID，对应访客记录被清理后为 NULL
     */
    @TableField("visitor_id")
    private Long visitorId;

    /**
     * 访问时已登录的本站用户ID，由服务端会话读取，匿名访问时为 NULL
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 访问文章详情页时对应的文章ID，非文章页面为 NULL
     */
    @TableField("article_id")
    private Long articleId;

    /**
     * 所属子站点编码，取值为 home、blog 或 cv，由服务端核验
     */
    @TableField("site_code")
    private String siteCode;

    /**
     * 访问页面路径，不记录 Token 等敏感查询参数
     */
    @TableField("page_path")
    private String pagePath;

    /**
     * 访问时的页面标题
     */
    @TableField("page_title")
    private String pageTitle;

    /**
     * 来源页面URL，写入前由应用去除敏感查询参数
     */
    @TableField("referer")
    private String referer;

    /**
     * 访问来源IP地址，仅从可信代理链中提取
     */
    @TableField("ip_address")
    private String ipAddress;

    /**
     * 访问时的浏览器 User-Agent 标识
     */
    @TableField("user_agent")
    private String userAgent;

    /**
     * 页面访问时间
     */
    @TableField("view_time")
    private LocalDateTime viewTime;
}

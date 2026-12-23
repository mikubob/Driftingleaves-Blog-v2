package com.xuan.enumeration;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 手动排序业务范围枚举 - 维护支持人工调整排序的数据表与字段白名单
 * 排序查询与更新仅允许使用服务端预登记的表名、主键列、展示列和兜底排序规则，防止 SQL 注入。
 */
@Getter
@RequiredArgsConstructor
public enum ManualOrderScope {

    /**
     * 简历技能列表排序范围
     */
    SKILL("cv_skill", "skill_id", "name", "skill_id ASC"),

    /**
     * 简历个人经历列表排序范围
     */
    EXPERIENCE("cv_experience", "experience_id", "title", "start_date DESC, experience_id DESC"),

    /**
     * 主页社交链接列表排序范围
     */
    SOCIAL("home_social_link", "social_id", "name", "social_id ASC"),

    /**
     * 博客文章分类列表排序范围
     */
    CATEGORY("blog_category", "category_id", "category_name", "category_id ASC"),

    /**
     * 博客友情链接列表排序范围
     */
    LINK("blog_friend_link", "link_id", "link_name", "link_id ASC"),

    /**
     * 博客背景音乐列表排序范围
     */
    MUSIC("blog_music", "music_id", "title", "music_id ASC"),

    /**
     * 后台系统菜单列表排序范围
     */
    MENU("sys_menu", "menu_id", "menu_name", "menu_id ASC");

    /**
     * 对应的数据库物理表名
     */
    private final String table;

    /**
     * 主键 ID 列名
     */
    private final String idColumn;

    /**
     * 用于页面展示或日志记录的名称列名
     */
    private final String labelColumn;

    /**
     * 当排序值相同时使用的稳定兜底排序子句
     */
    private final String tieOrder;
}

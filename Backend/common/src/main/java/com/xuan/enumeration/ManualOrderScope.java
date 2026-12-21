package com.xuan.enumeration;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 排序查询只使用服务端登记的表名和列名。 */
@Getter
@RequiredArgsConstructor
public enum ManualOrderScope {
    SKILL("cv_skill", "skill_id", "name", "skill_id ASC"),
    EXPERIENCE("cv_experience", "experience_id", "title", "start_date DESC, experience_id DESC"),
    SOCIAL("home_social_link", "social_id", "name", "social_id ASC"),
    CATEGORY("blog_category", "category_id", "category_name", "category_id ASC"),
    LINK("blog_friend_link", "link_id", "link_name", "link_id ASC"),
    MUSIC("blog_music", "music_id", "title", "music_id ASC"),
    MENU("sys_menu", "menu_id", "menu_name", "menu_id ASC");

    private final String table;
    private final String idColumn;
    private final String labelColumn;
    private final String tieOrder;
}

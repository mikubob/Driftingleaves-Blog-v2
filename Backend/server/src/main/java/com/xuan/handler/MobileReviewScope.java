package com.xuan.handler;

import com.xuan.constant.AuthConstant;

import java.util.Map;

/**
 * 移动端审核范围计算器 - 为移动端管理待审摘要与待审列表计算评论和留言的有效审核数据范围
 * 严格取查询权限与审核权限的数据范围交集，避免仅拥有单侧权限或低范围权限时越权查看待审内容。
 */
public final class MobileReviewScope {

    /**
     * 工具类禁止外部实例化
     */
    private MobileReviewScope() {
    }

    /**
     * 计算移动端评论待审列表的有效数据范围
     * 取 {@code blog:comment:query} 与 {@code blog:comment:review} 的范围交集：缺少任一权限返回 null，仅当两者均为 ALL 时返回 ALL，否则收紧为 SELF（仅限本人文章）。
     *
     * @param scopes 当前用户各权限码到数据范围的映射
     * @return 有效审核范围（ALL、SELF），无权审核时返回 null
     */
    public static String comments(Map<String, String> scopes) {
        String query = scopes.get("blog:comment:query");
        String review = scopes.get("blog:comment:review");
        if (query == null || review == null) {
            return null;
        }
        return AuthConstant.SCOPE_ALL.equals(query) && AuthConstant.SCOPE_ALL.equals(review) ? AuthConstant.SCOPE_ALL : AuthConstant.SCOPE_SELF;
    }

    /**
     * 判断当前用户是否允许在移动端审核留言
     * 留言不属于单个作者名下，因此查询与审核权限均须覆盖全部数据（ALL）。
     *
     * @param scopes 当前用户各权限码到数据范围的映射
     * @return 同时具备全部留言的查询与审核权限返回 true，否则返回 false
     */
    public static boolean canReviewMessages(Map<String, String> scopes) {
        return AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:query"))
                && AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:review"));
    }
}

package com.xuan.security;

import com.xuan.constant.AuthConstant;

import java.util.Map;

/** 为移动端待审摘要和列表确定评论与留言的审核范围。 */
public final class MobileReviewScope {

    private MobileReviewScope() {
    }

    /**
     * 取评论查询和审核范围的交集，缺少任一权限时返回 null，任一范围为 SELF 时仅限本人文章。
     *
     * @param scopes 当前账号各权限的数据范围
     * @return 审核范围，缺少查询或审核权限时为 null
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
     * 判断是否可以审核留言，查询和审核权限都须覆盖全部留言（ALL）。
     *
     * @param scopes 当前账号各权限的数据范围
     * @return 是否同时拥有全站留言查询和审核权限
     */
    public static boolean canReviewMessages(Map<String, String> scopes) {
        return AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:query"))
                && AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:review"));
    }
}

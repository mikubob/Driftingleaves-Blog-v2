package com.xuan.policy;

import com.xuan.constant.DataScope;

import java.util.Map;

/** 为移动端待审摘要和列表确定评论与留言的审核范围。 */
public final class MobileReviewScope {

    private MobileReviewScope() {
    }

    /** 取评论查询和审核范围的交集，缺少任一权限时返回 null，任一范围为 SELF 时仅限本人文章。 */
    public static String comments(Map<String, String> scopes) {
        String query = scopes.get("blog:comment:query");
        String review = scopes.get("blog:comment:review");
        if (query == null || review == null) {
            return null;
        }
        return DataScope.ALL.equals(query) && DataScope.ALL.equals(review) ? DataScope.ALL : DataScope.SELF;
    }

    /** 判断是否可以审核留言，查询和审核权限都须覆盖全部留言（ALL）。 */
    public static boolean canReviewMessages(Map<String, String> scopes) {
        return DataScope.ALL.equals(scopes.get("blog:message:query"))
                && DataScope.ALL.equals(scopes.get("blog:message:review"));
    }
}

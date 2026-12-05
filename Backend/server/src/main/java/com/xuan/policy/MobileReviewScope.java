package com.xuan.policy;

import java.util.Map;

/** 计算手机可审核的待审范围，供摘要和列表共用。 */
public final class MobileReviewScope {

    private MobileReviewScope() {
    }

    /** 取评论查询与审核权限的交集，任一为 SELF 时按文章作者限制。 */
    public static String comments(Map<String, String> scopes) {
        String query = scopes.get("blog:comment:query");
        String review = scopes.get("blog:comment:review");
        if (query == null || review == null) {
            return null;
        }
        return "ALL".equals(query) && "ALL".equals(review) ? "ALL" : "SELF";
    }

    /** 留言查询与审核都必须为 ALL。 */
    public static boolean canReviewMessages(Map<String, String> scopes) {
        return "ALL".equals(scopes.get("blog:message:query"))
                && "ALL".equals(scopes.get("blog:message:review"));
    }
}

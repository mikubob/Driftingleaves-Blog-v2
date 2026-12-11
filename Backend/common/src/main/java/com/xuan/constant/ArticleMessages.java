package com.xuan.constant;

/** 提供文章、分类和标签提示。 */
public final class ArticleMessages {

    public static final String SLUG_CONFLICT = "URL 标识已存在，不允许重复，请修改后重试。";
    public static final String CATEGORY_NAME_CONFLICT = "分类名称已存在，不允许重复，请修改后重试。";
    public static final String CATEGORY_SLUG_CONFLICT = "分类 URL 标识已存在，不允许重复，请修改后重试。";
    public static final String TAG_NAME_CONFLICT = "标签名称已存在，不允许重复，请修改后重试。";
    public static final String TAG_SLUG_CONFLICT = "标签 URL 标识已存在，不允许重复，请修改后重试。";
    public static final String INVALID_ATTACHMENT_OR_COVER = "文章附件或封面地址无效，请先保存草稿，再通过当前文章上传并插入图片；外部封面请使用有效的 HTTP(S) 地址。";
    public static final String ARTICLE_NOT_FOUND = "文章不存在";
    public static final String AUTHOR_NOT_FOUND = "作者不存在";
    public static final String CATEGORY_NOT_FOUND = "分类不存在";
    public static final String PUBLISH_DRAFT_FIRST = "草稿须先发布";
    public static final String REFERENCES_CHANGED = "文章的附件或标签已有变化，请刷新详情后再操作。";
    public static final String TAG_NOT_FOUND = "标签不存在";
    public static final String MARKDOWN_TOO_LARGE = "文章正文不能超过 1 MiB，请缩短后重试。";
    public static final String ORIGINAL_URL_REQUIRED = "转载或翻译文章需要填写有效的原文链接。";
    public static final String INVALID_PUBLICATION_CONTENT = "请填写文章正文，转载或翻译的文章还需填写有效的原文链接。";
    public static final String TRASH_ARTICLE_READ_ONLY = "回收站文章不可编辑或发布";
    public static final String BODY_TEMPORARILY_UNAVAILABLE = "文章正文暂不可用";
    public static final String ARTICLE_REVISION_CONFLICT = "文章已有更新，请刷新详情后再操作。";
    public static final String ARTICLE_NOT_IN_TRASH = "文章不在回收站";
    public static final String DELETE_REQUIRES_TRASH = "仅允许永久删除回收站文章";
    public static final String CATEGORY_REVISION_CONFLICT = "分类已有更新，请刷新详情后再操作。";
    public static final String BODY_UNAVAILABLE = "文章正文不可用";
    public static final String TAG_REVISION_CONFLICT = "标签已有更新，请刷新详情后再操作。";

    private ArticleMessages() {
    }
}

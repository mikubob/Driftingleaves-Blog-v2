/**
 * 整理文章和互动组件使用的展示字段，id和计数保持字符串。
 * @param {object} article 文章记录
 * @returns {object} 文章展示数据
 */
export function articleView(article) {
  return {
    slug: article.slug,
    title: article.title,
    summary: article.summary,
    isTop: article.isTop,
    publishTime: article.publishTime,
    viewCount: article.viewCount,
    commentCount: article.commentCount,
    likeCount: article.likeCount,
    id: article.articleId,
    coverImage: article.coverUrl,
    categoryName: article.category?.categoryName,
    tagNames: article.tags.map((tag) => tag.tagName),
  }
}

/**
 * 整理评论和留言的展示字段，作者已删除时使用占位昵称。
 * @param {object} item 评论或留言记录
 * @returns {object} 互动展示数据
 */
export function discussionView(item) {
  return {
    ...item,
    id: item.commentId || item.messageId,
    nickname: item.author?.nickname || '已删除的用户',
    avatar: item.author?.avatar,
  }
}

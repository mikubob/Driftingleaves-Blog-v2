-- 已有库升级前请备份，空库直接使用初始化脚本。
SET NAMES utf8mb4;

ALTER TABLE blog_article
  MODIFY COLUMN view_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计浏览量',
  ADD COLUMN comment_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '自身及全部祖先审核通过的评论数' AFTER view_count;

-- 回填已有文章的公开可见评论数（自身及全部祖先均为 status = 1 的评论）
UPDATE blog_article a
LEFT JOIN (
  WITH RECURSIVE visible_comments AS (
    SELECT c.comment_id, c.article_id
    FROM blog_comment c
    WHERE c.parent_id IS NULL
      AND c.status = 1
    UNION ALL
    SELECT child.comment_id, child.article_id
    FROM blog_comment child
    INNER JOIN visible_comments parent
      ON child.parent_id = parent.comment_id
     AND child.article_id = parent.article_id
    WHERE child.status = 1
  )
  SELECT article_id, COUNT(*) AS visible_count
  FROM visible_comments
  GROUP BY article_id
) stats ON stats.article_id = a.article_id
SET a.comment_count = COALESCE(stats.visible_count, 0);

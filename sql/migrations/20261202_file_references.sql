-- 从现网已移除历史外键的 V2 结构升级。已有 blog_article_file 和 blog_file_deletion。
-- 停止应用和其他写入，备份后在目标库运行。客户端遇错即停。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS blog_file_reference_migration (
  source_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '引用来源',
  source_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '来源记录的主键或配置键',
  file_id BIGINT NOT NULL COMMENT '站内文件ID',
  PRIMARY KEY (source_type, source_key, file_id),
  KEY idx_file_reference_file (file_id, source_type, source_key)
) ENGINE=InnoDB COMMENT='站内文件引用，随业务记录在同一事务内维护';

START TRANSACTION;
DELETE FROM blog_file_reference_migration;
INSERT INTO blog_file_reference_migration (source_type, source_key, file_id)
SELECT 'ARTICLE', article_id, file_id FROM blog_article_file;

INSERT INTO blog_file_reference_migration (source_type, source_key, file_id)
SELECT 'MUSIC', m.music_id, f.file_id
FROM blog_music m JOIN blog_file f
  ON CONCAT('/api/v1/blog/music/files/', f.file_id, '/content') IN (m.cover_url, m.audio_url, m.lyric_url);

-- 同一记录内重复出现的展示图片只回填一次。
INSERT INTO blog_file_reference_migration (source_type, source_key, file_id)
WITH display_files AS (
    SELECT file_id FROM blog_file WHERE REGEXP_LIKE(object_key, '(^|/)publicimage/[^/]+$', 'c')
    UNION
    SELECT file_id FROM blog_file_deletion WHERE REGEXP_LIKE(object_key, '(^|/)publicimage/[^/]+$', 'c')
)
SELECT 'USER', CAST(b.user_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM sys_user b JOIN display_files f
  ON REGEXP_LIKE(b.avatar, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'OWNER', CAST(b.profile_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM site_owner_profile b JOIN display_files f
  ON REGEXP_LIKE(b.avatar, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'LINK', CAST(b.link_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_friend_link b JOIN display_files f
  ON REGEXP_LIKE(b.avatar, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'EXPERIENCE', CAST(b.experience_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM cv_experience b JOIN display_files f
  ON REGEXP_LIKE(b.logo_url, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c') OR REGEXP_LIKE(b.content, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'SKILL', CAST(b.skill_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM cv_skill b JOIN display_files f
  ON REGEXP_LIKE(b.icon, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'SOCIAL', CAST(b.social_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM home_social_link b JOIN display_files f
  ON REGEXP_LIKE(b.icon, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'MUSIC_IMAGE', CAST(b.music_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_music b JOIN display_files f
  ON REGEXP_LIKE(b.cover_url, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'ARTICLE_IMAGE', CAST(b.article_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_article b JOIN display_files f
  ON REGEXP_LIKE(b.cover_url, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'ARTICLE_IMAGE', CAST(b.article_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_article_content b JOIN display_files f
  ON REGEXP_LIKE(b.markdown_content, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c') OR REGEXP_LIKE(b.html_content, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'COMMENT', CAST(b.comment_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_comment b JOIN display_files f
  ON REGEXP_LIKE(b.content, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'MESSAGE', CAST(b.message_id AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_message b JOIN display_files f
  ON REGEXP_LIKE(b.content, CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c')
UNION
SELECT 'CONFIG', CAST(b.config_key AS CHAR CHARACTER SET ascii) COLLATE ascii_bin, f.file_id
FROM blog_site_config b JOIN display_files f
  ON REGEXP_LIKE(CAST(b.config_value AS CHAR), CONCAT('/blog/display-images/', f.file_id, '([^[:alnum:]_/%-]|$)'), 'c');
COMMIT;

-- 两张表一起切换；回填中途失败时，旧表仍完整，可在停写期间重跑。
RENAME TABLE blog_article_file TO blog_article_file_before_unification,
             blog_file_reference_migration TO blog_file_reference;

-- 汇总回填结果，核对文章附件条数与保留表一致。
SELECT source_type, COUNT(*) AS reference_count, COUNT(DISTINCT file_id) AS file_count
FROM blog_file_reference
GROUP BY source_type
ORDER BY source_type;

SELECT (SELECT COUNT(*) FROM blog_article_file_before_unification) AS old_article_reference_count,
       (SELECT COUNT(*) FROM blog_file_reference WHERE source_type = 'ARTICLE') AS new_article_reference_count;

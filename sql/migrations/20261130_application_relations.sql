-- 移除由应用接管的数据关联约束，保留关联字段、主键和唯一索引。
-- 适用已完成 Phase 4 的存量库。备份后暂停旧版本写入，在选定的 V2 库中执行。
-- 全部语句成功后启动配套应用。DDL 单独提交，中断后按 ../README.md 核对并继续。
SET NAMES utf8mb4;

-- 1. 移除账号、角色、权限和菜单的外键，应用在删除时清理授权关系。
ALTER TABLE sys_user_oauth
  DROP FOREIGN KEY fk_oauth_user;

ALTER TABLE sys_user_role
  DROP FOREIGN KEY fk_user_role_user,
  DROP FOREIGN KEY fk_user_role_role;

ALTER TABLE sys_role_permission
  DROP FOREIGN KEY fk_role_permission_role,
  DROP FOREIGN KEY fk_role_permission_permission;

ALTER TABLE sys_menu
  DROP FOREIGN KEY fk_menu_parent,
  DROP FOREIGN KEY fk_menu_permission;

ALTER TABLE sys_role_menu
  DROP FOREIGN KEY fk_role_menu_role,
  DROP FOREIGN KEY fk_role_menu_menu;

-- 2. 移除文章及其附属数据的外键，应用先检查引用，再按事务清理关联。
ALTER TABLE blog_article
  DROP FOREIGN KEY fk_article_author,
  DROP FOREIGN KEY fk_article_category;

ALTER TABLE blog_article_content
  DROP FOREIGN KEY fk_content_article;

ALTER TABLE blog_article_tag
  DROP FOREIGN KEY fk_article_tag_article,
  DROP FOREIGN KEY fk_article_tag_tag;

ALTER TABLE blog_comment
  DROP FOREIGN KEY fk_comment_article,
  DROP FOREIGN KEY fk_comment_user,
  DROP FOREIGN KEY fk_comment_parent,
  DROP FOREIGN KEY fk_comment_root;

-- 会话查询使用以 article_id 开头的 idx_comment_root。
ALTER TABLE blog_comment
  DROP INDEX fk_comment_root;

ALTER TABLE blog_article_like
  DROP FOREIGN KEY fk_like_article,
  DROP FOREIGN KEY fk_like_user;

-- 3. 移除其余业务及历史记录的外键，保留业务字段供应用维护。
ALTER TABLE blog_friend_link
  DROP FOREIGN KEY fk_friend_link_applicant;

ALTER TABLE blog_friend_link_quota
  DROP FOREIGN KEY fk_friend_link_quota_user;

ALTER TABLE blog_file
  DROP FOREIGN KEY fk_file_uploader;

ALTER TABLE blog_article_file
  DROP FOREIGN KEY fk_article_file_article,
  DROP FOREIGN KEY fk_article_file_file;

ALTER TABLE blog_message
  DROP FOREIGN KEY fk_message_user,
  DROP FOREIGN KEY fk_message_parent,
  DROP FOREIGN KEY fk_message_root;

ALTER TABLE blog_rss_subscription
  DROP FOREIGN KEY fk_rss_user;

ALTER TABLE blog_page_view
  DROP FOREIGN KEY fk_view_visitor,
  DROP FOREIGN KEY fk_view_user,
  DROP FOREIGN KEY fk_view_article;

ALTER TABLE sys_operation_log
  DROP FOREIGN KEY fk_log_user;

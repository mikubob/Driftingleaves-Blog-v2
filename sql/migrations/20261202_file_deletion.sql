-- 保存待物理删除的存储对象，允许提交后的清理失败按原文件id重试。
CREATE TABLE IF NOT EXISTS blog_file_deletion (
  file_id BIGINT NOT NULL COMMENT '已删除的文件ID',
  uploader_id BIGINT NOT NULL COMMENT '原上传者ID，用于重试时检查范围',
  storage_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '存储类型',
  bucket VARCHAR(255) NOT NULL COMMENT 'OSS Bucket，本地存储为空',
  object_key VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '待清理的存储对象键',
  PRIMARY KEY (file_id)
) ENGINE=InnoDB COMMENT='待删除的存储对象';

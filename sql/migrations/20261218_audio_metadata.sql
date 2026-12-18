-- 已完成统一文件引用迁移的 V2 库仅执行一次。停写并备份，选择目标库，遇错即停。
SET NAMES utf8mb4;

CREATE TABLE blog_audio_metadata (
  audio_file_id BIGINT NOT NULL COMMENT '原始音频文件ID，关联blog_file.file_id',
  title VARCHAR(200) DEFAULT NULL COMMENT '内嵌曲目标题',
  artist VARCHAR(200) DEFAULT NULL COMMENT '内嵌歌手或作者',
  album VARCHAR(200) DEFAULT NULL COMMENT '内嵌专辑名称',
  duration_ms BIGINT UNSIGNED DEFAULT NULL COMMENT '解析得到的音频时长，单位毫秒',
  cover_file_id BIGINT DEFAULT NULL COMMENT '自动提取的内嵌封面文件ID，关联blog_file.file_id',
  lyric_file_id BIGINT DEFAULT NULL COMMENT '自动提取的内嵌歌词文件ID，关联blog_file.file_id',
  lyric_type VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '内嵌歌词格式：lrc、json或txt',
  parse_status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '解析状态：READY/PARTIAL/EMPTY/UNSUPPORTED/FAILED',
  parser_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '解析器及规则版本',
  error_code VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '可安全展示的解析失败分类码',
  parsed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '最近解析时间（UTC）',
  PRIMARY KEY (audio_file_id),
  CONSTRAINT ck_audio_metadata_status CHECK (parse_status IN ('READY', 'PARTIAL', 'EMPTY', 'UNSUPPORTED', 'FAILED')),
  CONSTRAINT ck_audio_metadata_lyric CHECK (
    (lyric_file_id IS NULL AND lyric_type IS NULL)
    OR (lyric_file_id IS NOT NULL AND lyric_type IS NOT NULL AND lyric_type IN ('lrc', 'json', 'txt'))
  )
) ENGINE=InnoDB COMMENT='站内音频最近一次内嵌元数据解析结果';

ALTER TABLE blog_music
  ADD COLUMN album VARCHAR(200) DEFAULT NULL COMMENT '专辑名称' AFTER artist,
  ADD COLUMN audio_file_id BIGINT DEFAULT NULL COMMENT '站内音频文件ID，外链为NULL' AFTER audio_url,
  ADD COLUMN override_fields JSON DEFAULT NULL COMMENT '人工覆盖或主动清空的字段白名单数组，如["TITLE","COVER"]' AFTER lyric_type,
  ADD KEY idx_music_audio_file (audio_file_id);

-- 按完整路径逐字节匹配，不把外链、异常数字或已删除的文件绑定到其他文件。
-- 保留原更新时间与所有播放字段，时长为零也是已填写。
UPDATE blog_music m
LEFT JOIN blog_file f
  ON BINARY m.audio_url = CONCAT('/api/v1/blog/music/files/', f.file_id, '/content')
SET m.audio_file_id = f.file_id,
    m.override_fields = JSON_MERGE_PRESERVE(
      JSON_ARRAY('TITLE'),
      IF(NULLIF(TRIM(m.artist), '') IS NULL, JSON_ARRAY(), JSON_ARRAY('ARTIST')),
      IF(NULLIF(TRIM(m.album), '') IS NULL, JSON_ARRAY(), JSON_ARRAY('ALBUM')),
      IF(m.duration_seconds IS NULL, JSON_ARRAY(), JSON_ARRAY('DURATION')),
      IF(NULLIF(TRIM(m.cover_url), '') IS NULL, JSON_ARRAY(), JSON_ARRAY('COVER')),
      IF(m.lyric_url IS NULL, JSON_ARRAY(), JSON_ARRAY('LYRIC'))
    ),
    m.update_time = m.update_time
WHERE m.override_fields IS NULL;

-- 核对未解析出文件ID的站内路径，外链不在此列。
SELECT music_id, audio_url
FROM blog_music
WHERE audio_file_id IS NULL AND audio_url LIKE '/api/v1/blog/music/files/%';

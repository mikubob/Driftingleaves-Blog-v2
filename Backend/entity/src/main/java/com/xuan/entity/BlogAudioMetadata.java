package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 保存原音频最近一次解析结果，派生文件由引用表保护。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_audio_metadata")
public class BlogAudioMetadata implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 原始音频文件 ID。 */
    @TableId(value = "audio_file_id", type = IdType.INPUT)
    private Long audioFileId;

    /** 曲名。 */
    @TableField("title")
    private String title;

    /** 演唱者。 */
    @TableField("artist")
    private String artist;

    /** 专辑名称。 */
    @TableField("album")
    private String album;

    /** 原始时长（毫秒）。 */
    @TableField("duration_ms")
    private Long durationMs;

    /** 解析出的封面文件 ID。 */
    @TableField("cover_file_id")
    private Long coverFileId;

    /** 解析出的歌词文件 ID。 */
    @TableField("lyric_file_id")
    private Long lyricFileId;

    /** 歌词格式。 */
    @TableField("lyric_type")
    private String lyricType;

    /** 最近一次解析状态。 */
    @TableField("parse_status")
    private String parseStatus;

    /** 解析器版本。 */
    @TableField("parser_version")
    private String parserVersion;

    /** 解析失败时的错误码。 */
    @TableField("error_code")
    private String errorCode;

    /** 最近一次解析时间。 */
    @TableField("parsed_at")
    private LocalDateTime parsedAt;
}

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

/**
 * 音频元数据实体类 - 表示站内音频文件的内嵌元数据解析信息
 * 映射 blog_audio_metadata 表，保存原始音频最近一次解析得到的曲目、封面与歌词信息，派生文件由文件引用表保护
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_audio_metadata")
public class BlogAudioMetadata implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，原始音频文件ID，关联 blog_file.file_id
     */
    @TableId(value = "audio_file_id", type = IdType.INPUT)
    private Long audioFileId;

    /**
     * 解析出的曲目名称
     */
    @TableField("title")
    private String title;

    /**
     * 解析出的演唱者或作者
     */
    @TableField("artist")
    private String artist;

    /**
     * 解析出的专辑名称
     */
    @TableField("album")
    private String album;

    /**
     * 解析出的原始音频时长（毫秒）
     */
    @TableField("duration_ms")
    private Long durationMs;

    /**
     * 自动提取的内嵌封面文件ID，关联 blog_file.file_id
     */
    @TableField("cover_file_id")
    private Long coverFileId;

    /**
     * 自动提取的内嵌歌词文件ID，关联 blog_file.file_id
     */
    @TableField("lyric_file_id")
    private Long lyricFileId;

    /**
     * 内嵌歌词格式，支持 lrc、json 或 txt，无歌词时为 NULL
     */
    @TableField("lyric_type")
    private String lyricType;

    /**
     * 最近一次解析状态：READY、PARTIAL、EMPTY、UNSUPPORTED 或 FAILED
     */
    @TableField("parse_status")
    private String parseStatus;

    /**
     * 解析器及规则版本号
     */
    @TableField("parser_version")
    private String parserVersion;

    /**
     * 解析失败时的安全分类错误码
     */
    @TableField("error_code")
    private String errorCode;

    /**
     * 最近一次解析时间（UTC）
     */
    @TableField("parsed_at")
    private LocalDateTime parsedAt;
}

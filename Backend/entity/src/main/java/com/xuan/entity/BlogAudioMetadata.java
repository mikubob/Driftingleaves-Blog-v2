package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 保存原音频最近一次解析结果，派生文件由引用表保护。 */
@Data
@TableName("blog_audio_metadata")
public class BlogAudioMetadata {

    /** 原始音频文件 ID。 */
    @TableId(type = IdType.INPUT)
    private Long audioFileId;
    /** 曲名。 */
    private String title;
    /** 演唱者。 */
    private String artist;
    /** 专辑名称。 */
    private String album;
    /** 原始时长（毫秒）。 */
    private Long durationMs;
    /** 解析出的封面文件 ID。 */
    private Long coverFileId;
    /** 解析出的歌词文件 ID。 */
    private Long lyricFileId;
    /** 歌词格式。 */
    private String lyricType;
    /** 最近一次解析状态。 */
    private String parseStatus;
    /** 解析器版本。 */
    private String parserVersion;
    /** 解析失败时的错误码。 */
    private String errorCode;
    /** 最近一次解析时间。 */
    private LocalDateTime parsedAt;

}

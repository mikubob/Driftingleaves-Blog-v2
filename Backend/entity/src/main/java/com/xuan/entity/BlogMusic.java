package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xuan.entity.base.AuditedEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.math.BigDecimal;
import java.util.List;

/**
 * 展示曲目的音频来源、封面和歌词，手动覆盖的字段与自动解析结果分开保存。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_music")
public class BlogMusic extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 音乐ID
    @TableId(value = "music_id", type = IdType.AUTO)
    private Long musicId;

    // 标题
    @TableField("title")
    private String title;

    // 歌手
    @TableField("artist")
    private String artist;

    /** 专辑名称。 */
    @TableField("album")
    private String album;

    /** 站内音频文件 ID，使用外链时为空。 */
    @TableField("audio_file_id")
    private Long audioFileId;

    /** 数据库保留 SQL NULL，后台始终返回按固定顺序整理的数组。 */
    @JsonIgnore
    @TableField("override_fields")
    private String overrideFieldsJson;

    /** 手动指定、无需从音频元数据同步的字段。 */
    @TableField(exist = false)
    private List<String> overrideFields;

    // 时长（秒）
    @TableField("duration_seconds")
    private BigDecimal durationSeconds;

    // 封面图URL
    @TableField("cover_url")
    private String coverUrl;

    // 音频URL
    @TableField("audio_url")
    private String audioUrl;

    // 歌词URL
    @TableField("lyric_url")
    private String lyricUrl;

    // 歌词类型
    @TableField("lyric_type")
    private String lyricType;

    // 排序权重
    @TableField("sort_order")
    private Integer sortOrder;

    // 状态
    @TableField("status")
    private Integer status;
}

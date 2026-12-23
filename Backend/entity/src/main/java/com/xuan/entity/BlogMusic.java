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
 * 背景音乐实体类 - 表示站点播放列表中的音乐曲目信息
 * 映射 blog_music 表，管理展示曲目的音频来源、封面、歌词及排序状态，手动覆盖的字段与音频自动解析结果分开记录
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

    /**
     * 主键，音乐ID
     */
    @TableId(value = "music_id", type = IdType.AUTO)
    private Long musicId;

    /**
     * 音乐标题
     */
    @TableField("title")
    private String title;

    /**
     * 歌手或作者
     */
    @TableField("artist")
    private String artist;

    /**
     * 专辑名称
     */
    @TableField("album")
    private String album;

    /**
     * 站内音频文件ID，关联 blog_file.file_id；使用外部音频链接时为 NULL
     */
    @TableField("audio_file_id")
    private Long audioFileId;

    /**
     * 人工覆盖字段的 JSON 文本存储值；数据库保留 SQL NULL，后台接口统一转换为固定顺序的列表返回
     */
    @JsonIgnore
    @TableField("override_fields")
    private String overrideFieldsJson;

    /**
     * 手动指定或主动清空、无需从音频元数据自动同步覆盖的字段白名单（非数据库字段）
     */
    @TableField(exist = false)
    private List<String> overrideFields;

    /**
     * 音乐时长（秒），未知时为 NULL
     */
    @TableField("duration_seconds")
    private BigDecimal durationSeconds;

    /**
     * 封面图URL
     */
    @TableField("cover_url")
    private String coverUrl;

    /**
     * 音频资源URL，写入和读取前由应用校验协议与文件访问权限
     */
    @TableField("audio_url")
    private String audioUrl;

    /**
     * 歌词资源URL，无歌词时为 NULL
     */
    @TableField("lyric_url")
    private String lyricUrl;

    /**
     * 歌词格式，支持 lrc、json 或 txt，无歌词时为 NULL
     */
    @TableField("lyric_type")
    private String lyricType;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 展示状态：0-隐藏，1-展示
     */
    @TableField("status")
    private Integer status;
}

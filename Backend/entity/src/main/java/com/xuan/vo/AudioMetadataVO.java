package com.xuan.vo;

import com.xuan.entity.BlogAudioMetadata;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.function.Function;

/** 返回后台音频默认值，时长使用数字，文件 ID 按全站规则输出字符串。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AudioMetadataVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 原始音频文件 ID */
    private Long audioFileId;

    /** 最近一次解析状态 */
    private String parseStatus;

    /** 解析器版本 */
    private String parserVersion;

    /** 解析失败时的错误码 */
    private String errorCode;

    /** 最近一次解析时间 */
    private LocalDateTime parsedAt;

    /** 曲名 */
    private String title;

    /** 演唱者 */
    private String artist;

    /** 专辑名称 */
    private String album;

    /** 截取整秒后的音频时长 */
    private BigDecimal durationSeconds;

    /** 原始时长（毫秒） */
    private BigDecimal durationMs;

    /** 解析出的封面文件 ID */
    private Long coverFileId;

    /** 封面访问路径 */
    private String coverUrl;

    /** 解析出的歌词文件 ID */
    private Long lyricFileId;

    /** 歌词访问路径 */
    private String lyricUrl;

    /** 歌词格式 */
    private String lyricType;

    /**
     * 统一生成曲目保存和后台预览所用的默认值。
     *
     * @param id 原始音频文件 ID
     * @param row 最近一次解析结果，可为空
     * @param cdnUrl 按派生文件 ID 获取 CDN 地址
     * @return 预览和保存共用的音频默认值
     */
    public static AudioMetadataVO from(Long id, BlogAudioMetadata row, Function<Long, String> cdnUrl) {
        if (row == null) {
            row = new BlogAudioMetadata();
        }
        Long ms = row.getDurationMs();
        return AudioMetadataVO.builder()
                .audioFileId(id)
                .parseStatus(row.getParseStatus())
                .parserVersion(row.getParserVersion())
                .errorCode(row.getErrorCode())
                .parsedAt(row.getParsedAt())
                .title(row.getTitle())
                .artist(row.getArtist())
                .album(row.getAlbum())
                .durationSeconds(ms == null ? null : BigDecimal.valueOf(ms / 1000))
                .durationMs(ms == null ? null : BigDecimal.valueOf(ms))
                .coverFileId(row.getCoverFileId())
                .coverUrl(url(row.getCoverFileId(), cdnUrl))
                .lyricFileId(row.getLyricFileId())
                .lyricUrl(url(row.getLyricFileId(), cdnUrl))
                .lyricType(row.getLyricType())
                .build();
    }

    /** 优先使用派生文件自己的 CDN 地址，否则由公开音乐接口检查引用。 */
    private static String url(Long id, Function<Long, String> cdnUrl) {
        if (id == null) {
            return null;
        }
        String url = cdnUrl.apply(id);
        return url != null ? url : "/api/v1/blog/music/files/" + id + "/content";
    }
}

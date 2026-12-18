package com.xuan.vo;

import com.xuan.entity.BlogAudioMetadata;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 返回后台音频默认值，时长使用数字，文件id按全站规则输出字符串。 */
public record AudioMetadataVO(Long audioFileId, String parseStatus, String parserVersion,
        String errorCode, LocalDateTime parsedAt, String title, String artist, String album,
        BigDecimal durationSeconds, BigDecimal durationMs, Long coverFileId, String coverUrl,
        Long lyricFileId, String lyricUrl, String lyricType) {

    /** 统一生成曲目保存和后台预览所用的默认值。 */
    public static AudioMetadataVO from(Long id, BlogAudioMetadata row) {
        if (row == null) {
            row = new BlogAudioMetadata();
        }
        Long ms = row.getDurationMs();
        return new AudioMetadataVO(id, row.getParseStatus(), row.getParserVersion(), row.getErrorCode(),
                row.getParsedAt(), row.getTitle(), row.getArtist(), row.getAlbum(),
                ms == null ? null : BigDecimal.valueOf(ms / 1000), ms == null ? null : BigDecimal.valueOf(ms),
                row.getCoverFileId(), url(row.getCoverFileId()), row.getLyricFileId(),
                url(row.getLyricFileId()), row.getLyricType());
    }

    /** 只生成站内音乐路径，读取时仍需检查展示曲目引用。 */
    private static String url(Long id) {
        return id == null ? null : "/api/v1/blog/music/files/" + id + "/content";
    }
}

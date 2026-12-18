package com.xuan.vo;

import com.xuan.entity.BlogAudioMetadata;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 返回后台音频默认值，时长使用数字，文件 ID 按全站规则输出字符串。
 *
 * @param audioFileId 原始音频文件 ID
 * @param parseStatus 最近一次解析状态
 * @param parserVersion 解析器版本
 * @param errorCode 解析失败时的错误码
 * @param parsedAt 最近一次解析时间
 * @param title 曲名
 * @param artist 演唱者
 * @param album 专辑名称
 * @param durationSeconds 截取整秒后的音频时长
 * @param durationMs 原始时长（毫秒）
 * @param coverFileId 解析出的封面文件 ID
 * @param coverUrl 封面访问路径
 * @param lyricFileId 解析出的歌词文件 ID
 * @param lyricUrl 歌词访问路径
 * @param lyricType 歌词格式
 */
public record AudioMetadataVO(Long audioFileId, String parseStatus, String parserVersion,
        String errorCode, LocalDateTime parsedAt, String title, String artist, String album,
        BigDecimal durationSeconds, BigDecimal durationMs, Long coverFileId, String coverUrl,
        Long lyricFileId, String lyricUrl, String lyricType) {

    /**
     * 统一生成曲目保存和后台预览所用的默认值。
     *
     * @param id 原始音频文件 ID
     * @param row 最近一次解析结果，可为空
     * @return 预览和保存共用的音频默认值
     */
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

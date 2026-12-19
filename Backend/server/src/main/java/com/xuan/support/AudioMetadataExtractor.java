package com.xuan.support;

import com.xuan.entity.BlogAudioMetadata;
import com.xuan.properties.ImageProperties;
import com.xuan.utils.FileUtils;
import com.xuan.utils.ImageCompressUtils;
import lombok.RequiredArgsConstructor;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.images.Artwork;
import org.jaudiotagger.tag.wav.WavTag;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/** 从已校验的本地音频读取标签，不访问标签中的外部地址。 */
@Component
@RequiredArgsConstructor
public class AudioMetadataExtractor {

    private static final Logger TAG_LOG = Logger.getLogger("org.jaudiotagger");
    private static final int MAX_COVER_BYTES = 5 * 1024 * 1024;
    private static final int MAX_TAG_BYTES = 16 * 1024 * 1024;
    private static final int FRONT_COVER = 3;
    private static final Set<String> SUPPORTED = Set.of("mp3", "flac", "m4a", "ogg", "wav");

    static {
        TAG_LOG.setLevel(Level.OFF);
    }

    private final FileContentValidator policy;
    private final ImageProperties images;

    /**
     * 已通过校验的派生文件。
     *
     * @param extension 文件扩展名
     * @param bytes 已校验的文件内容
     */
    public record Attachment(String extension, byte[] bytes) {
    }

    /**
     * 返回可入库的标签和待保存的文件。
     *
     * @param metadata 音频解析结果
     * @param cover 内嵌封面，可为空
     * @param lyric 内嵌歌词，可为空
     */
    public record Extraction(BlogAudioMetadata metadata, Attachment cover, Attachment lyric) {
    }

    /**
     * 按服务端确定的格式选择读取器，临时文件不需要改名；底层读写异常向上抛出以便保留旧缓存。
     *
     * @param path 待检查的临时文件路径
     * @param extension 服务端确认的扩展名
     * @return 音频元数据及可保存的封面和歌词
     */
    public Extraction extract(Path path, String extension) throws IOException {
        BlogAudioMetadata row = new BlogAudioMetadata();
        row.setParserVersion("1.0");
        row.setParsedAt(LocalDateTime.now(ZoneOffset.UTC));
        try {
            if (!SUPPORTED.contains(extension) || ("ogg".equals(extension) && isOpus(path))) {
                row.setParseStatus("UNSUPPORTED");
                row.setErrorCode("UNSUPPORTED_FORMAT");
                return new Extraction(row, null, null);
            }
            // 进入解析库前先拦住超大 ID3 标签，避免第三方库按标签长度申请超大直接内存。
            if ("mp3".equals(extension) && isOversizedId3Tag(path)) {
                row.setParseStatus("FAILED");
                row.setErrorCode("PARSE_FAILED");
                return new Extraction(row, null, null);
            }
            AudioFile audio = AudioFileIO.readAs(path.toFile(), extension);
            Tag tag = audio.getTag();
            if (tag instanceof WavTag wav) {
                // WAV 的 INFO 块只含基础文本，封面和歌词需要从 ID3 块读取。
                wav.syncToId3FromInfoIfEmpty();
                tag = wav.getID3Tag();
            }
            if (tag == null || tag.isEmpty()) {
                row.setParseStatus("EMPTY");
                return new Extraction(row, null, null);
            }

            // 1. 各字段独立读取，损坏的图片或歌词不影响其他标签。
            row.setTitle(text(tag, FieldKey.TITLE, row));
            row.setArtist(text(tag, FieldKey.ARTIST, row));
            row.setAlbum(text(tag, FieldKey.ALBUM, row));
            Attachment cover = cover(tag, row);
            Attachment lyric = lyric(tag, row);
            if (row.getTitle() == null && row.getArtist() == null && row.getAlbum() == null
                    && cover == null && lyric == null) {
                row.setParseStatus("EMPTY");
                return new Extraction(row, null, null);
            }

            // 2. 单独的音频头不算标签，只有取得可用标签才提供时长。
            double seconds = audio.getAudioHeader().getPreciseTrackLength();
            if (seconds >= 0 && seconds < 4294967296L) {
                row.setDurationMs((long) (seconds * 1000));
            } else {
                row.setErrorCode("INVALID_TAG");
            }
            row.setParseStatus(row.getErrorCode() == null ? "READY" : "PARTIAL");
            return new Extraction(row, cover, lyric);
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            BlogAudioMetadata failed = new BlogAudioMetadata();
            failed.setParserVersion(row.getParserVersion());
            failed.setParsedAt(row.getParsedAt());
            failed.setParseStatus("FAILED");
            failed.setErrorCode("PARSE_FAILED");
            return new Extraction(failed, null, null);
        }
    }

    /** 检查 MP3 开头的 ID3v2 标签声明长度，超过上限时不交给第三方库整块读入内存。 */
    private boolean isOversizedId3Tag(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            // 1. 先确认文件含有完整的标签头
            byte[] header = input.readNBytes(10);
            if (header.length < 10 || header[0] != 'I' || header[1] != 'D' || header[2] != '3') {
                return false;
            }
            // 2. 按每字节七位还原标签长度
            int size = ((header[6] & 0x7F) << 21)
                    | ((header[7] & 0x7F) << 14)
                    | ((header[8] & 0x7F) << 7)
                    | (header[9] & 0x7F);
            return size > MAX_TAG_BYTES;
        }
    }

    /** Ogg 容器也可能装的是 Opus，首包从分段表之后开始。 */
    private boolean isOpus(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            input.skipNBytes(26);
            input.skipNBytes(input.read());
            return "OpusHead".equals(new String(input.readNBytes(8), StandardCharsets.US_ASCII));
        }
    }

    /** 清理控制字符，过长的标签不截断。 */
    private String text(Tag tag, FieldKey key, BlogAudioMetadata row) {
        // 1. 读取标签并处理解析异常
        String raw;
        try {
            raw = tag.getFirst(key);
        } catch (RuntimeException invalid) {
            // 部分容器缺少对应字段的读取器。
            row.setErrorCode("INVALID_TAG");
            return null;
        }
        // 2. 清理文本并限制字段长度
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String value = raw.replaceAll("\\p{Cc}", "").strip();
        if (!value.isEmpty() && value.codePointCount(0, value.length()) <= 200) {
            return value;
        }
        row.setErrorCode("INVALID_TAG");
        return null;
    }

    /** 通用歌词键对应 USLT、LYRICS 和 ©lyr，另检查 Vorbis 的非同步歌词。 */
    private Attachment lyric(Tag tag, BlogAudioMetadata row) {
        try {
            // 1. 优先读取标准歌词，缺失时尝试备用字段
            String value = tag.getFirst(FieldKey.LYRICS);
            if ((value == null || value.isBlank()) && tag.hasField("UNSYNCEDLYRICS")) {
                value = tag.getFirst("UNSYNCEDLYRICS");
            }
            if (value == null || value.isEmpty()) {
                return null;
            }
            // 2. 检查字符数和编码后的字节数
            int limit = FileUtils.maxBytes("txt");
            if (value.length() > limit) {
                throw policy.invalid();
            }
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > limit) {
                throw policy.invalid();
            }
            // 3. 识别时间戳并按歌词格式校验
            String type = FileContentValidator.LRC_TIMESTAMP.matcher(value).find() ? "lrc" : "txt";
            policy.validateLyrics(bytes, type);
            row.setLyricType(type);
            return new Attachment(type, bytes);
        } catch (RuntimeException invalid) {
            row.setErrorCode("INVALID_TAG");
            return null;
        }
    }

    /** 优先正面封面，候选图在解码前限长，损坏时继续找下一张。 */
    private Attachment cover(Tag tag, BlogAudioMetadata row) {
        // 1. 读取内嵌封面列表
        List<Artwork> pictures;
        try {
            pictures = new ArrayList<>(tag.getArtworkList());
            pictures.sort(Comparator.comparing(image -> image.getPictureType() != FRONT_COVER));
        } catch (RuntimeException invalid) {
            row.setErrorCode("INVALID_TAG");
            return null;
        }
        // 2. 逐张尝试，跳过损坏或超限的封面
        for (Artwork picture : pictures) {
            try {
                byte[] bytes = picture.getBinaryData();
                if (bytes == null || bytes.length < 12 || bytes.length > MAX_COVER_BYTES) {
                    throw policy.invalid();
                }
                String extension = switch (bytes[0] & 255) {
                    case 0xff -> "jpg";
                    case 0x89 -> "png";
                    case 'R' -> "webp";
                    default -> throw policy.invalid();
                };
                // 3. 解码压缩后按输出格式复查大小
                BufferedImage decoded = policy.validateImage(bytes, extension);
                byte[] compressed = ImageCompressUtils.compress(bytes, decoded, extension, images);
                if (images.isEnabled()) {
                    extension = images.getOutputFormat().toLowerCase(Locale.ROOT);
                }
                if (compressed.length > FileUtils.maxBytes(extension)) {
                    throw policy.invalid();
                }
                return new Attachment(extension, compressed);
            } catch (IOException | RuntimeException invalid) {
                row.setErrorCode("INVALID_TAG");
            }
        }
        return null;
    }
}

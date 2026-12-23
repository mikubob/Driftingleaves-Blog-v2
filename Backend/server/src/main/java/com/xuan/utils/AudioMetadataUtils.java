package com.xuan.utils;

import com.xuan.entity.BlogAudioMetadata;
import com.xuan.properties.ImageProperties;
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

/**
 * 音频元数据解析工具类 - 负责从已校验的本地音频文件提取标题、歌手、专辑、时长、封面与内嵌歌词
 * 仅在本地离线解析，绝不访问标签内可能包含的外部链接；解析前拦截超大 ID3 标签头与非支持编码（如 Ogg Opus），单项封面或歌词损坏时降级为 PARTIAL 而保留其余合法元数据。
 */
@Component
@RequiredArgsConstructor
public class AudioMetadataUtils {

    /**
     * JAudioTagger 底层 JUL 日志器，关闭其冗余解析输出
     */
    private static final Logger TAG_LOG = Logger.getLogger("org.jaudiotagger");

    /**
     * 单张内嵌封面字节数上限（5 MiB）
     */
    private static final int MAX_COVER_BYTES = 5 * 1024 * 1024;

    /**
     * MP3 ID3v2 标签头允许的最大声明体积（16 MiB），防范超大标签内存攻击
     */
    private static final int MAX_TAG_BYTES = 16 * 1024 * 1024;

    /**
     * ID3 图片类型码：正面封面（Front Cover）
     */
    private static final int FRONT_COVER = 3;

    /**
     * 支持提取元数据的音频扩展名白名单
     */
    private static final Set<String> SUPPORTED = Set.of("mp3", "flac", "m4a", "ogg", "wav");

    static {
        TAG_LOG.setLevel(Level.OFF);
    }

    /**
     * 文件上传内容校验工具，用于校验内嵌封面图片与歌词格式
     */
    private final FileUploadUtils policy;

    /**
     * 图片压缩配置属性，用于统一处理提取出的封面图片
     */
    private final ImageProperties images;

    /**
     * 音频派生产物附件记录 - 封装已通过安全校验的封面图片或歌词字节
     *
     * @param extension 校验或压缩后的最终文件扩展名
     * @param bytes 附件二进制内容
     */
    public record Attachment(String extension, byte[] bytes) {
    }

    /**
     * 音频元数据提取结果记录 - 汇总待入库元数据与可选派生产物
     *
     * @param metadata 提取出的音频元数据实体
     * @param cover 提取并校验通过的封面图片，缺失或损坏时为 null
     * @param lyric 提取并校验通过的歌词文件，缺失或损坏时为 null
     */
    public record Extraction(BlogAudioMetadata metadata, Attachment cover, Attachment lyric) {
    }

    /**
     * 按服务端确认的扩展名解析本地音频文件的标签与内嵌资源
     * 无需重命名临时文件即可直接解析；底层磁盘 IO 异常向上抛出，以便调用方保留旧元数据缓存。
     *
     * @param path 本地已落盘的音频文件路径
     * @param extension 服务端校验确认的小写扩展名
     * @return 元数据提取结果（包含 READY、PARTIAL、EMPTY、UNSUPPORTED 或 FAILED 状态）
     * @throws IOException 读取本地文件发生底层 IO 异常时抛出
     */
    public Extraction extract(Path path, String extension) throws IOException {
        BlogAudioMetadata row = new BlogAudioMetadata();
        row.setParserVersion("1.0");
        row.setParsedAt(LocalDateTime.now(ZoneOffset.UTC));
        try {
            // 1. 过滤不支持的容器格式与 Ogg 封装的 Opus 音频
            if (!SUPPORTED.contains(extension) || ("ogg".equals(extension) && isOpus(path))) {
                row.setParseStatus("UNSUPPORTED");
                row.setErrorCode("UNSUPPORTED_FORMAT");
                return new Extraction(row, null, null);
            }

            // 2. 进入解析库前先拦截超大 ID3v2 标签头，防止第三方库按声明长度申请超大内存
            if ("mp3".equals(extension) && isOversizedId3Tag(path)) {
                row.setParseStatus("FAILED");
                row.setErrorCode("PARSE_FAILED");
                return new Extraction(row, null, null);
            }

            // 3. 调用 JAudioTagger 解析容器标签；WAV 的 INFO 块仅含基础文本，需同步并切换至 ID3 块读取封面和歌词
            AudioFile audio = AudioFileIO.readAs(path.toFile(), extension);
            Tag tag = audio.getTag();
            if (tag instanceof WavTag wav) {
                wav.syncToId3FromInfoIfEmpty();
                tag = wav.getID3Tag();
            }
            if (tag == null || tag.isEmpty()) {
                row.setParseStatus("EMPTY");
                return new Extraction(row, null, null);
            }

            // 4. 逐项独立提取文本、封面与歌词，单字段损坏仅标记错误码而不阻断其余有效标签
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

            // 5. 仅在存在有效标签时记录音频时长，并根据是否存在部分字段异常确定最终状态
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
            // 6. 解析库内部格式异常统一降级为 FAILED，不向外泄露第三方解析堆栈
            BlogAudioMetadata failed = new BlogAudioMetadata();
            failed.setParserVersion(row.getParserVersion());
            failed.setParsedAt(row.getParsedAt());
            failed.setParseStatus("FAILED");
            failed.setErrorCode("PARSE_FAILED");
            return new Extraction(failed, null, null);
        }
    }

    /**
     * 预检 MP3 文件头部的 ID3v2 标签声明体积是否超过安全上限
     *
     * @param path MP3 音频文件路径
     * @return 标签体积超过 {@link #MAX_TAG_BYTES} 返回 true，否则返回 false
     * @throws IOException 读取文件头失败时抛出
     */
    private boolean isOversizedId3Tag(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            // 1. 校验 10 字节 ID3v2 文件头标识
            byte[] header = input.readNBytes(10);
            if (header.length < 10 || header[0] != 'I' || header[1] != 'D' || header[2] != '3') {
                return false;
            }
            // 2. 按 Syncsafe 7 位整数解码标签体积并与上限比对
            int size = ((header[6] & 0x7F) << 21)
                    | ((header[7] & 0x7F) << 14)
                    | ((header[8] & 0x7F) << 7)
                    | (header[9] & 0x7F);
            return size > MAX_TAG_BYTES;
        }
    }

    /**
     * 判断 Ogg 容器首个数据包是否为 Opus 编码流
     * Ogg 首包位于 26 字节页头及紧随其后的分段表之后。
     *
     * @param path Ogg 音频文件路径
     * @return 首包魔数为 OpusHead 返回 true，否则返回 false
     * @throws IOException 读取文件头失败时抛出
     */
    private boolean isOpus(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            input.skipNBytes(26);
            input.skipNBytes(input.read());
            return "OpusHead".equals(new String(input.readNBytes(8), StandardCharsets.US_ASCII));
        }
    }

    /**
     * 读取并清洗指定文本标签字段
     * 去除控制字符且不静默截断超长文本；超过 200 字符或容器不支持该键时标记 INVALID_TAG 并返回 null。
     *
     * @param tag 音频标签对象
     * @param key 目标字段键
     * @param row 待更新错误码的元数据记录
     * @return 清洗后的合法文本，缺失或非法时返回 null
     */
    private String text(Tag tag, FieldKey key, BlogAudioMetadata row) {
        String raw;
        try {
            raw = tag.getFirst(key);
        } catch (RuntimeException invalid) {
            // 部分音频容器未实现对应标签字段读取器
            row.setErrorCode("INVALID_TAG");
            return null;
        }
        // 清理控制字符并按 Unicode 码点数校验长度上限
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

    /**
     * 提取并校验音频内嵌歌词
     * 优先读取通用歌词键（对应 ID3 USLT、Vorbis LYRICS 与 MP4 ©lyr），缺失时回退读取 Vorbis 非同步歌词字段 UNSYNCEDLYRICS。
     *
     * @param tag 音频标签对象
     * @param row 待写入歌词类型或错误码的元数据记录
     * @return 校验通过的歌词附件，无歌词或格式非法时返回 null
     */
    private Attachment lyric(Tag tag, BlogAudioMetadata row) {
        try {
            // 1. 优先读取标准歌词字段，空白时回退读取 UNSYNCEDLYRICS
            String value = tag.getFirst(FieldKey.LYRICS);
            if ((value == null || value.isBlank()) && tag.hasField("UNSYNCEDLYRICS")) {
                value = tag.getFirst("UNSYNCEDLYRICS");
            }
            if (value == null || value.isEmpty()) {
                return null;
            }

            // 2. 校验字符数与 UTF-8 字节数不超过文本附件大小上限
            int limit = FileUtils.maxBytes("txt");
            if (value.length() > limit) {
                throw policy.invalid();
            }
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > limit) {
                throw policy.invalid();
            }

            // 3. 根据是否包含标准时间戳识别 lrc/txt 类型，并复用上传校验策略检查内容合法性
            String type = FileUploadUtils.LRC_TIMESTAMP.matcher(value).find() ? "lrc" : "txt";
            policy.validateLyrics(bytes, type);
            row.setLyricType(type);
            return new Attachment(type, bytes);
        } catch (RuntimeException invalid) {
            row.setErrorCode("INVALID_TAG");
            return null;
        }
    }

    /**
     * 提取、校验并按配置压缩音频内嵌封面图片
     * 优先尝试正面封面（Front Cover），解码前先限制字节数，单张封面损坏时记录告警码并继续尝试下一张候选图片。
     *
     * @param tag 音频标签对象
     * @param row 待更新错误码的元数据记录
     * @return 首张校验与压缩通过的封面附件；无有效封面时返回 null
     */
    private Attachment cover(Tag tag, BlogAudioMetadata row) {
        // 1. 读取内嵌图片列表并将正面封面排在最前
        List<Artwork> pictures;
        try {
            pictures = new ArrayList<>(tag.getArtworkList());
            pictures.sort(Comparator.comparing(image -> image.getPictureType() != FRONT_COVER));
        } catch (RuntimeException invalid) {
            row.setErrorCode("INVALID_TAG");
            return null;
        }

        // 2. 逐张校验魔数、真实解码图像并按全局图片策略压缩，跳过损坏或超限的候选图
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

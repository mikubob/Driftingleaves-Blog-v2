package com.xuan.support;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

/**
 * 上传文件二进制内容校验规则，按图片、音频和歌词的真实文件头及结构校验，不信任声明的 Content-Type。
 */
@Component
@RequiredArgsConstructor
public class FileContentValidator {

    static final Pattern LRC_TIMESTAMP = Pattern.compile("\\[[0-9]{1,6}:[0-5][0-9](?:\\.[0-9]{1,3})?]");

    private final JsonMapper jsonMapper;

    /**
     * 只信 ImageIO 识别结果，先读尺寸限制内存，再实际解码；声明的 Content-Type 不参与。
     *
     * @param path 待检查的临时文件路径
     * @param extension 服务端确认的扩展名
     * @return 已验证并解码的图片
     */
    public BufferedImage validateImage(Path path, String extension) {
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            return decodeImage(input, extension);
        } catch (IOException exception) {
            throw invalid();
        }
    }

    /**
     * 内嵌图片与单独上传的图片执行相同的尺寸和解码检查。
     *
     * @param bytes 图片内容
     * @param extension 服务端确认的扩展名
     * @return 已验证并解码的图片
     */
    public BufferedImage validateImage(byte[] bytes, String extension) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            return decodeImage(input, extension);
        } catch (IOException exception) {
            throw invalid();
        }
    }

    /** 校验真实格式后再分配像素空间。 */
    private BufferedImage decodeImage(ImageInputStream input, String extension) throws IOException {
        // 1. 通过 ImageIO 识别真实图片格式，校验与扩展名一致。
        Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
        if (!readers.hasNext()) {
            throw invalid();
        }
        ImageReader reader = readers.next();
        try {
            reader.setInput(input, true, true);
            String format = reader.getFormatName().toLowerCase(Locale.ROOT);
            boolean matched = switch (extension) {
                case "png" -> "png".equals(format);
                case "jpg", "jpeg" -> "jpeg".equals(format);
                case "webp" -> "webp".equals(format);
                default -> false;
            };
            if (!matched) {
                throw invalid();
            }

            // 2. 解码前先检查宽高与总像素上限，防止图片炸弹耗尽内存。
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > 10000 || height > 10000 || (long) width * height > 25000000) {
                throw invalid();
            }

            // 3. 注册警告监听并完整解码，确保图片数据无损坏或畸形块。
            reader.addIIOReadWarningListener((source, warning) -> {
                throw invalid();
            });
            BufferedImage image = reader.read(0);
            if (image == null) {
                throw invalid();
            }
            return image;
        } finally {
            reader.dispose();
        }
    }

    /**
     * 按文件头校验音频容器和首个音频帧，直接读取临时文件必要字节，不将整个音频文件载入堆内存。
     *
     * @param path 待检查的临时文件路径
     * @param size 文件字节数
     * @param extension 服务端确认的扩展名
     */
    public void validateAudio(Path path, long size, String extension) throws IOException {
        // 1. 按扩展名检查对应的音频结构
        boolean valid = false;
        if ("flac".equals(extension)) {
            valid = validFlac(path, size);
        } else if ("aac".equals(extension)) {
            valid = validAdts(path, size);
        } else if ("m4a".equals(extension)) {
            // 2. 检查容器中是否同时存在音轨和媒体数据
            try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
                Set<String> parts = new HashSet<>();
                scanBoxes(file, size, "root", parts, 4096);
                valid = parts.containsAll(Set.of("ftyp", "soun", "mdat"));
            }
        } else if (size >= 44 && "wav".equals(extension)) {
            // 交给 JDK 直接从文件识别音频格式，保留带 LIST/JUNK 等附加块的合法 WAV。
            try {
                AudioFileFormat format = AudioSystem.getAudioFileFormat(path.toFile());
                valid = AudioFileFormat.Type.WAVE.equals(format.getType());
            } catch (IOException | UnsupportedAudioFileException exception) {
                valid = false;
            }
        } else if (size >= 35 && ("ogg".equals(extension) || "opus".equals(extension))) {
            // 3. 根据分段表定位首包并核对编码
            byte[] header = readPrefix(path, 300);
            if (header.length >= 35) {
                int segments = header[26] & 0xff;
                int payload = 27 + segments;
                valid = ascii(header, 0, 4).equals("OggS") && header[4] == 0 && segments > 0
                        && payload + 8 <= header.length && (header[27] & 255) >= 8
                        && payload + (header[27] & 255) <= size
                        && (ascii(header, payload, 8).equals("OpusHead")
                        || ("ogg".equals(extension) && header[payload] == 1
                        && ascii(header, payload + 1, 6).equals("vorbis")));
            }
        } else if (size >= 4 && "mp3".equals(extension)) {
            // 4. 跳过标签后检查首帧参数
            long offset = audioOffset(path, size);
            if (offset + 4 <= size) {
                byte[] frame = readAt(path, offset, 4);
                if (frame.length == 4) {
                    int version = (frame[1] >> 3) & 3;
                    int bitrateIndex = (frame[2] >> 4) & 15;
                    int rateIndex = (frame[2] >> 2) & 3;
                    valid = (frame[0] & 0xff) == 0xff && (frame[1] & 0xe6) == 0xe2
                            && version != 1 && bitrateIndex > 0 && bitrateIndex < 15 && rateIndex < 3;
                    if (valid) {
                        // 5. 根据码率和采样率确认首帧完整
                        int[] rates = {44100, 48000, 32000};
                        int[] bitrates = version == 3
                                ? new int[]{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320}
                                : new int[]{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
                        int rate = rates[rateIndex];
                        if (version != 3) {
                            rate /= version == 2 ? 2 : 4;
                        }
                        int frameBytes = (version == 3 ? 144000 : 72000) * bitrates[bitrateIndex] / rate
                                + ((frame[2] >> 1) & 1);
                        valid = offset + frameBytes <= size;
                    }
                }
            }
        }
        // 6. 统一拒绝格式不符的文件
        if (!valid) {
            throw invalid();
        }
    }

    /**
     * 歌词必须为 UTF-8 文本；JSON 行使用秒数 time 与纯文本 text。
     *
     * @param bytes 歌词内容
     * @param extension 服务端确认的扩展名
     */
    public void validateLyrics(byte[] bytes, String extension) {
        // 1. 严格按 UTF-8 解码并去除可选 BOM，拒绝空白和非法控制字符。
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw invalid();
        }
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.isBlank() || text.codePoints().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw invalid();
        }

        // 2. LRC 须至少包含一条时间戳；JSON 须为非空数组且每行含非负有限秒数 time 与文本 text。
        if ("lrc".equals(extension) && !LRC_TIMESTAMP.matcher(text).find()) {
            throw invalid();
        }
        if (!"json".equals(extension)) {
            return;
        }
        try {
            JsonNode lines = jsonMapper.readTree(text);
            if (!lines.isArray() || lines.isEmpty()) {
                throw invalid();
            }
            for (JsonNode line : lines) {
                if (!line.isObject() || !line.path("time").isNumber() || !line.path("text").isString()
                        || !Double.isFinite(line.path("time").asDouble()) || line.path("time").asDouble() < 0) {
                    throw invalid();
                }
            }
        } catch (JacksonException exception) {
            throw invalid();
        }
    }

    /**
     * 内容校验失败不回显文件内容、名称或解析器异常。
     *
     * @return 不含文件内容的业务异常
     */
    public BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.UNRECOGNIZED_CONTENT);
    }

    /** 跳过前置 ID3v2 标签，检查版本、保留位和标签长度，v2.4 可另带尾标。 */
    private long audioOffset(Path path, long size) throws IOException {
        // 1. 识别标签头
        byte[] id3 = readPrefix(path, 10);
        if (id3.length < 10 || !"ID3".equals(ascii(id3, 0, 3))) {
            return 0;
        }
        int version = id3[3];
        if (version < 2 || version > 4 || id3[4] == -1 || (id3[5] & (0xff >> version)) != 0
                || (id3[6] | id3[7] | id3[8] | id3[9]) < 0) {
            throw invalid();
        }
        // 2. 计算标签长度，计入可选尾部
        long offset = 10L + (id3[6] << 21 | id3[7] << 14 | id3[8] << 7 | id3[9]);
        if (version == 4 && (id3[5] & 0x10) != 0) {
            byte[] footer = readAt(path, offset, 10);
            if (footer.length != 10 || !"3DI".equals(ascii(footer, 0, 3))
                    || !Arrays.equals(id3, 3, 10, footer, 3, 10)) {
                throw invalid();
            }
            offset += 10;
        }
        // 3. 确保标签后仍有音频数据
        if (offset >= size) {
            throw invalid();
        }
        return offset;
    }

    /** 检查 FLAC 首块和音频参数，按块长跳过封面等元数据后确认首帧同步字。 */
    private boolean validFlac(Path path, long size) throws IOException {
        // 1. 定位流头并检查最小长度
        long offset = audioOffset(path, size);
        if (size - offset < 52) {
            return false;
        }
        // 2. 核对流标识和音频参数
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            file.seek(offset);
            byte[] header = new byte[42];
            file.readFully(header);
            ByteBuffer info = ByteBuffer.wrap(header);
            if (!"fLaC".equals(ascii(header, 0, 4)) || (info.getInt(4) & 0x7fffffff) != 34
                    || info.getChar(8) < 16 || info.getChar(10) < info.getChar(8)) {
                return false;
            }
            int parameters = info.getInt(18);
            int sampleRate = parameters >>> 12;
            int channels = ((parameters >>> 9) & 7) + 1;
            int bitDepth = ((parameters >>> 4) & 31) + 1;
            if (sampleRate == 0 || bitDepth < 4) {
                return false;
            }

            // 3. 限制元数据块数量并逐块检查边界
            int block = info.getInt(4);
            for (int count = 0; block >= 0; count++) {
                if (count >= 4096 || size - file.getFilePointer() < 4) {
                    return false;
                }
                block = file.readInt();
                int type = (block >>> 24) & 127;
                int length = block & 0xffffff;
                if (type == 0 || type == 127 || length > size - file.getFilePointer()) {
                    return false;
                }
                file.seek(file.getFilePointer() + length);
            }
            // 4. 核对首帧标识与声道配置
            if (size - file.getFilePointer() < 10 || (file.readUnsignedShort() & 0xfffe) != 0xfff8) {
                return false;
            }
            int format = file.readUnsignedByte();
            int assignment = file.readUnsignedByte() >>> 4;
            // 独立声道按编号加一，左右声道差分编码仅适用于双声道。
            int frameChannels = assignment < 8 ? assignment + 1 : 2;
            return (format >>> 4) != 0 && (format & 15) != 15
                    && assignment <= 10 && frameChannels == channels;
        }
    }

    /** 逐帧检查 ADTS 同步字、采样率索引和帧长，包含校验码的帧头多占两字节。 */
    private boolean validAdts(Path path, long size) throws IOException {
        // 1. 跳过开头的音频标签
        long offset = audioOffset(path, size);
        try (InputStream input = new BufferedInputStream(Files.newInputStream(path))) {
            input.skipNBytes(offset);
            byte[] header = new byte[7];
            int frames = 0;
            // 2. 逐帧核对同步字和帧长
            while (offset < size) {
                if (input.readNBytes(header, 0, 7) != 7 || header[0] != -1
                        || (header[1] & 0xf6) != 0xf0 || ((header[2] >>> 2) & 15) > 12) {
                    return false;
                }
                int headerLength = (header[1] & 1) == 0 ? 9 : 7;
                int length = ((header[3] & 3) << 11) | ((header[4] & 255) << 3) | ((header[5] & 255) >>> 5);
                if (length <= headerLength || length > size - offset) {
                    return false;
                }
                input.skipNBytes(length - 7);
                offset += length;
                frames++;
            }
            // 3. 至少需要两个完整帧
            return frames >= 2;
        }
    }

    /** 只沿 moov/trak/mdia 查轨道，限制盒子总数和各层长度，跳过媒体数据。 */
    private int scanBoxes(RandomAccessFile file, long end, String parent, Set<String> parts,
            int remaining) throws IOException {
        byte[] typeBytes = new byte[4];
        while (file.getFilePointer() < end) {
            // 1. 限制块数量并检查头部空间
            long start = file.getFilePointer();
            if (remaining == 0 || end - start < 8) {
                throw invalid();
            }
            remaining--;
            // 2. 解析普通长度、扩展长度或剩余长度
            long length = Integer.toUnsignedLong(file.readInt());
            file.readFully(typeBytes);
            String type = ascii(typeBytes, 0, 4);
            if (length == 1) {
                if (end - start < 16) {
                    throw invalid();
                }
                length = file.readLong();
            } else if (length == 0) {
                length = end - start;
            }
            if (length < file.getFilePointer() - start || length > end - start) {
                throw invalid();
            }
            // 3. 按层级收集容器信息和音轨
            long next = start + length;
            long payload = next - file.getFilePointer();
            if ("root".equals(parent) && "ftyp".equals(type)) {
                if (payload < 8 || payload % 4 != 0 || !parts.add("ftyp")) {
                    throw invalid();
                }
            } else if ("root".equals(parent) && "mdat".equals(type) && payload > 0) {
                parts.add("mdat");
            } else if (("root".equals(parent) && "moov".equals(type))
                    || ("moov".equals(parent) && "trak".equals(type))
                    || ("trak".equals(parent) && "mdia".equals(type))) {
                remaining = scanBoxes(file, next, type, parts, remaining);
            } else if ("mdia".equals(parent) && "hdlr".equals(type)) {
                if (payload < 24) {
                    throw invalid();
                }
                // 4. 拒绝视频轨道，只记录音频轨道
                file.skipBytes(8);
                file.readFully(typeBytes);
                String handler = ascii(typeBytes, 0, 4);
                if ("vide".equals(handler)) {
                    throw invalid();
                }
                if ("soun".equals(handler)) {
                    parts.add(handler);
                }
            }
            file.seek(next);
        }
        return remaining;
    }

    /**
     * 读取文件开头最多 maxBytes 字节，供二进制头校验使用。
     */
    private byte[] readPrefix(Path path, int maxBytes) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return input.readNBytes(maxBytes);
        }
    }

    /**
     * 从文件指定偏移读取固定字节，供音频跳过标签后校验文件头。
     */
    private byte[] readAt(Path path, long offset, int length) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            // 1. 从指定偏移量循环读取
            ByteBuffer buffer = ByteBuffer.allocate(length);
            int total = 0;
            while (total < length) {
                int read = channel.read(buffer, offset + total);
                if (read < 0) {
                    break;
                }
                total += read;
            }
            // 2. 提前到达文件末尾时只保留已读字节
            if (total == length) {
                return buffer.array();
            }
            byte[] partial = new byte[total];
            System.arraycopy(buffer.array(), 0, partial, 0, total);
            return partial;
        }
    }

    /**
     * 仅用于已检查长度的音频头，不解码用户文本。
     */
    private String ascii(byte[] bytes, int offset, int length) {
        return new String(bytes, offset, length, StandardCharsets.US_ASCII);
    }
}

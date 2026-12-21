package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** 按扩展名确定存储类型和大小上限，图片与歌词须能正常解析。 */
@Component
@RequiredArgsConstructor
public class FileUploadUtils {

    static final Pattern LRC_TIMESTAMP = Pattern.compile("\\[[0-9]{1,6}:[0-5][0-9](?:\\.[0-9]{1,3})?]");

    private final JsonMapper jsonMapper;

    public record Upload(String name, String extension, String mime, int limit) {
    }

    /** 未提供类型或使用通用二进制类型时沿用扩展名，显式声明的类型必须相符。 */
    public Upload check(MultipartFile upload, boolean publicImage) {
        String name = upload.getOriginalFilename();
        name = name == null ? "" : name.replaceAll("[/\\\\\\p{Cc}]", "").strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || upload.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_FILENAME_OR_EMPTY_FILE);
        }
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        int limit = FileUtils.maxBytes(extension);
        if (name.lastIndexOf('.') < 0 || limit == 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.UNSUPPORTED_FILE_TYPE);
        }
        String mime = FileUtils.mimeType(extension);
        if (publicImage && !mime.startsWith("image/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.PNG_OR_JPEG_REQUIRED);
        }
        if (upload.getSize() > limit) {
            throw new BusinessException(413, ErrorCodeConstant.PAYLOAD_TOO_LARGE, MessageConstant.FILE_TOO_LARGE);
        }

        String declared = upload.getContentType();
        if (declared != null && !declared.isBlank()) {
            String type = declared.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
            if (!mime.equals(type) && !"application/octet-stream".equals(type) && !alias(extension, type)) {
                throw invalid();
            }
        }
        return new Upload(name, extension, mime, limit);
    }

    private boolean alias(String extension, String type) {
        return switch (extension) {
            case "mp3" -> "audio/mp3".equals(type);
            case "flac" -> "audio/x-flac".equals(type);
            case "wav" -> "audio/x-wav".equals(type);
            case "m4a" -> "audio/x-m4a".equals(type) || "audio/m4a".equals(type);
            case "ogg", "opus" -> "application/ogg".equals(type) || "audio/opus".equals(type);
            case "aac" -> "audio/x-aac".equals(type);
            case "lrc" -> "application/x-subrip".equals(type) || "text/lrc".equals(type);
            default -> false;
        };
    }

    /** 解码前限制像素总数，上传图与内嵌封面共用相同规则。 */
    public BufferedImage validateImage(byte[] bytes, String extension) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            return decodeImage(input, extension);
        } catch (IOException exception) {
            throw invalid();
        }
    }

    /** 校验真实格式后再分配像素空间。 */
    private BufferedImage decodeImage(ImageInputStream input, String extension) throws IOException {
        // 通过 ImageIO 识别真实图片格式，校验与扩展名一致。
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

            // 解码前先检查宽高与总像素上限，防止图片炸弹耗尽内存。
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > 10000 || height > 10000 || (long) width * height > 25000000) {
                throw invalid();
            }

            // 注册警告监听并完整解码，确保图片数据无损坏或畸形块。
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

    public void validateLyrics(byte[] bytes, String extension) {
        // 严格按 UTF-8 解码并去除可选 BOM，拒绝空白和非法控制字符。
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

        // LRC 须至少包含一条时间戳；JSON 须为非空数组且每行含非负有限秒数 time 与文本 text。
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

    /** 内容校验失败不回显文件内容、名称或解析器异常。 */
    public BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.UNRECOGNIZED_CONTENT);
    }

}

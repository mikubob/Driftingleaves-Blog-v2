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

/**
 * 文件上传安全校验工具类 - 负责上传文件名清洗、类型与大小上限检查以及图片和歌词的真实内容解析校验
 * 服务端严格按白名单扩展名推导 MIME 类型与体积上限，图片在完整解码前先限制分辨率防范图片炸弹，歌词则校验 UTF-8 编码、LRC 时间戳或 JSON 结构合法性。
 */
@Component
@RequiredArgsConstructor
public class FileUploadUtils {

    /**
     * LRC 标准时间轴标记正则（如 {@code [01:23.45]}）
     */
    static final Pattern LRC_TIMESTAMP = Pattern.compile("\\[[0-9]{1,6}:[0-5][0-9](?:\\.[0-9]{1,3})?]");

    /**
     * JSON 解析器，用于校验 JSON 格式歌词结构
     */
    private final JsonMapper jsonMapper;

    /**
     * 上传预检结果记录 - 封装清洗后的文件名、规范化扩展名、服务端判定 MIME 与大小上限
     *
     * @param name 清洗后的安全展示文件名
     * @param extension 规范化小写扩展名
     * @param mime 服务端映射的标准 MIME 类型
     * @param limit 该文件类型允许的最大字节数
     */
    public record Upload(String name, String extension, String mime, int limit) {
    }

    /**
     * 对上传文件执行前置元数据校验（文件名、非空、扩展名白名单、体积上限与 Content-Type 一致性）
     * 客户端未声明 Content-Type 或声明为通用二进制流时沿用扩展名推导类型，显式声明其他类型时须与扩展名一致或命中兼容别名。
     *
     * @param upload Spring MVC 接收到的上传文件
     * @param publicImage 是否为仅允许图片类型的公开图片上传入口
     * @return 校验通过的上传文件元信息
     */
    public Upload check(MultipartFile upload, boolean publicImage) {
        // 1. 清洗路径分隔符与控制字符，校验文件名长度与文件非空
        String name = upload.getOriginalFilename();
        name = name == null ? "" : name.replaceAll("[/\\\\\\p{Cc}]", "").strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || upload.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_FILENAME_OR_EMPTY_FILE);
        }

        // 2. 提取小写扩展名并核对允许类型白名单、公开图片约束及体积上限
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

        // 3. 若客户端显式声明了 Content-Type，核对是否与标准 MIME、通用二进制或已知别名匹配
        String declared = upload.getContentType();
        if (declared != null && !declared.isBlank()) {
            String type = declared.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
            if (!mime.equals(type) && !"application/octet-stream".equals(type) && !alias(extension, type)) {
                throw invalid();
            }
        }
        return new Upload(name, extension, mime, limit);
    }

    /**
     * 判断客户端声明的 MIME 类型是否为指定音频或歌词扩展名的常见历史别名
     *
     * @param extension 小写文件扩展名
     * @param type 客户端声明的主媒体类型（已去除参数并转小写）
     * @return 属于合法兼容别名返回 true，否则返回 false
     */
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

    /**
     * 校验并完整解码图片字节内容
     * 在真正分配像素缓冲区前限制最大分辨率与总像素数，普通图片上传与音频内嵌封面复用同一规则。
     *
     * @param bytes 图片原始字节数组
     * @param extension 期望的小写图片扩展名（png、jpg、jpeg、webp）
     * @return 校验并完整解码后的 {@link BufferedImage} 对象
     */
    public BufferedImage validateImage(byte[] bytes, String extension) {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            return decodeImage(input, extension);
        } catch (IOException exception) {
            throw invalid();
        }
    }

    /**
     * 基于 ImageIO 校验真实图片格式、安全尺寸并执行无告警完整解码
     *
     * @param input 内存图片输入流
     * @param extension 期望的小写扩展名
     * @return 完整解码后的图像对象
     * @throws IOException 底层图像流读取异常时抛出
     */
    private BufferedImage decodeImage(ImageInputStream input, String extension) throws IOException {
        // 1. 通过 ImageIO 嗅探真实格式并核对是否与声明扩展名一致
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

            // 2. 解码前校验宽高（<=10000）与总像素数（<=2500 万），防范图片炸弹耗尽内存
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || width > 10000 || height > 10000 || (long) width * height > 25000000) {
                throw invalid();
            }

            // 3. 注册读取告警监听并执行全量像素解码，拒绝截断或含畸形数据块的图像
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
     * 校验歌词文件内容的编码、非法控制字符及对应格式结构（txt / lrc / json）
     *
     * @param bytes 歌词原始字节数组
     * @param extension 小写歌词扩展名
     */
    public void validateLyrics(byte[] bytes, String extension) {
        // 1. 严格按 UTF-8 解码，去除可选 UTF-8 BOM，拒绝纯空白或包含非法控制字符的文本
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

        // 2. LRC 格式要求至少包含一条合法时间轴；非 JSON 格式校验至此结束
        if ("lrc".equals(extension) && !LRC_TIMESTAMP.matcher(text).find()) {
            throw invalid();
        }
        if (!"json".equals(extension)) {
            return;
        }

        // 3. JSON 歌词要求为非空对象数组，且每行均含非负有限数值 time 与字符串 text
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
     * 构造内容校验失败的 400 业务异常
     * 不回显文件内容、原始文件名或底层解析器报错细节。
     *
     * @return 400 内容无法识别业务异常
     */
    public BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.UNRECOGNIZED_CONTENT);
    }

}

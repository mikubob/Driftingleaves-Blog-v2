package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 展示地址校验，只接受不含凭据和控制字符的完整 HTTP(S) 地址，不抓取内容。
 */
public final class UrlUtils {

    /**
     * 前端已注册的图标名称，其他图标可使用外部 URL。
     */
    private static final Set<String> ICONS = Set.of("document", "setting", "home", "chart", "folder", "tag", "chat",
            "link", "picture", "music", "mail", "user", "lock", "menu", "key", "github");
    /** 单个邮箱地址的格式限制。 */
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9]" +
                    "(?:[A-Za-z0-9-]*[A-Za-z0-9])?)+");
    /** 禁止充当公开展示地址的附件接口路径。 */
    private static final Pattern ATTACHMENT_API_PATH = Pattern.compile(
            "/api/v1/(blog|admin)/(articles/[^/]+/|music/)?files(?:[/;].*)?");

    private UrlUtils() {
    }

    /**
     * 检查图标，只允许已注册名称或外部 HTTP(S) 地址。
     *
     * @param value 图标名称或外部地址
     * @return 是否为空值、已注册图标或合法展示地址
     */
    public static boolean validIcon(String value) {
        return value == null || ICONS.contains(value) || valid(value);
    }

    /**
     * 检查社交链接中的邮箱地址，只允许单个邮箱，不接受查询参数、# 片段或控制字符。
     *
     * @param value 社交链接或 mailto 地址
     * @return 是否为空值或合法的社交链接
     */
    public static boolean validSocial(String value) {
        if (value != null && value.startsWith("mailto:")) {
            String email = value.substring(7);
            return email.length() <= 254 && EMAIL.matcher(email).matches()
                    && email.indexOf('?') < 0 && email.indexOf('#') < 0;
        }
        return valid(value);
    }

    /**
     * 检查展示链接，不访问远端，附件接口路径不能当作公开图片地址。
     *
     * @param value 待校验地址；null 交由字段必填约束处理
     * @return 是否为长度和结构合法的绝对 HTTP(S) 地址，null 返回 true
     */
    public static boolean valid(String value) {
        // 1. 是否必填由字段约束决定，只检查已提交的地址。
        if (value == null) {
            return true;
        }

        // 2. 先检查长度和控制字符，再检查协议、主机和用户信息。
        if (value.codePointCount(0, value.length()) > 2048
                || value.codePoints().anyMatch(Character::isISOControl)) {
            return false;
        }
        try {
            URI uri = new URI(value);
            if ((!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null) {
                return false;
            }
            // 3. 折叠路径前后都要检查，防止用多层编码或相对路径隐藏附件接口。
            String rawPath = uri.getRawPath();
            if (rawPath == null || rawPath.isEmpty()) {
                return true;
            }
            PathForms path = decodeAndNormalizePath(rawPath);
            return !ATTACHMENT_API_PATH.matcher(path.normalized().toLowerCase(Locale.ROOT)).matches()
                    && !ATTACHMENT_API_PATH.matcher(path.slashNormalized().toLowerCase(Locale.ROOT)).matches();
        } catch (URISyntaxException | IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * 逐层解码路径，保留路径中的加号，再统一斜杠并折叠相对路径段。
     *
     * @param rawPath URI 中尚未解码的路径
     * @return 用于识别附件及检查路径是否被改写的三种形式
     * @throws IllegalArgumentException 编码错误或解码后的路径无法解析
     */
    public static PathForms decodeAndNormalizePath(String rawPath) {
        // 1. 逐层解码，直到路径不再变化
        String decoded = rawPath;
        String previous;
        do {
            previous = decoded;
            decoded = URLDecoder.decode(decoded.replace("+", "%2B"), StandardCharsets.UTF_8);
        } while (!decoded.equals(previous) && decoded.contains("%"));

        // 2. 统一斜杠后再规范化路径层级
        String slashNormalized = decoded.replace('\\', '/');
        String normalized = URI.create("/" + slashNormalized.replaceFirst("^/+", "")).normalize().getPath();
        return new PathForms(decoded, slashNormalized, normalized);
    }

    /**
     * 同一路径在各处理阶段的结果。
     *
     * @param decoded 逐层解码后的路径，保留原斜杠方向
     * @param slashNormalized 统一使用正斜杠的路径
     * @param normalized 折叠相对路径段后的绝对路径
     */
    public record PathForms(String decoded, String slashNormalized, String normalized) {
    }

    /**
     * 检查头像地址，不合法时抛出业务错误，不返回原地址。
     *
     * @param value 待校验头像地址，可为 null
     * @throws BusinessException 地址无效时返回 VALIDATION_ERROR
     */
    public static void requireValid(String value) {
        if (!valid(value)) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_AVATAR_URL);
        }
    }
}

package com.xuan.utils;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * URL 安全校验工具类 - 提供展示链接、图标、社交地址、头像链接校验与多层路径规范化解码能力
 * 仅做纯本地语法与安全规则检查而不发起远端探测，禁止携带用户信息、控制字符及伪装为本站附件接口的地址。
 */
public final class UrlUtils {

    /**
     * 前端内置注册的合法图标名称白名单（白名单外的图标按外部 URL 校验）
     */
    private static final Set<String> ICONS = Set.of("document", "setting", "home", "chart", "folder", "tag", "chat",
            "link", "picture", "music", "mail", "user", "lock", "menu", "key", "github");

    /**
     * 社交 mailto 链接中单个邮箱地址的格式正则
     */
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9]" +
                    "(?:[A-Za-z0-9-]*[A-Za-z0-9])?)+");

    /**
     * 禁止作为公开展示地址使用的站内附件 API 路径匹配规则
     */
    private static final Pattern ATTACHMENT_API_PATH = Pattern.compile(
            "/api/v1/(blog|admin)/(articles/[^/]+/|music/)?files(?:[/;].*)?");

    private UrlUtils() {
    }

    /**
     * 校验图标标识是否为内置图标或合法的外部 HTTP(S) 图片地址
     *
     * @param value 待校验的图标名称或外部地址，可为 null
     * @return 为 null、命中内置图标白名单或为合法外部地址时返回 true
     */
    public static boolean validIcon(String value) {
        return value == null || ICONS.contains(value) || valid(value);
    }

    /**
     * 校验社交链接地址是否合法
     * 支持单个标准邮箱的 mailto: 协议（禁止查询串、锚点与超长邮箱），其余按公开 HTTP(S) 链接校验。
     *
     * @param value 待校验的社交链接或 mailto 地址，可为 null
     * @return 为 null 或符合社交链接规范时返回 true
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
     * 校验公开展示链接的语法与安全合规性
     * 仅允许长度不超过 2048 个码点、无控制字符、无用户信息的绝对 HTTP(S) 地址，并拦截经过编码或相对路径混淆的附件接口路径。
     *
     * @param value 待校验的地址字符串；传入 null 返回 true，由必填校验注解单独约束
     * @return 校验通过返回 true，否则返回 false
     */
    public static boolean valid(String value) {
        // 1. 允许 null 值，是否必填交由上层字段约束决定
        if (value == null) {
            return true;
        }

        // 2. 校验码点长度上限（2048）与禁止包含 ISO 控制字符
        if (value.codePointCount(0, value.length()) > 2048
                || value.codePoints().anyMatch(Character::isISOControl)) {
            return false;
        }
        try {
            // 3. 解析 URI 并校验协议为 http/https、主机非空且不包含用户信息凭据段
            URI uri = new URI(value);
            if ((!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null) {
                return false;
            }
            // 4. 逐层解码并折叠路径，拦截通过双重编码、反斜杠或相对段伪装的站内附件接口路径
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
     * 对原始 URI 路径执行逐层百分号解码、统一斜杠与相对路径段折叠
     * 解码前保留字面量加号（+）不被转为空格，返回各阶段形态供附件路径识别与改写检测共用。
     *
     * @param rawPath URI 中尚未解码的原始路径
     * @return 包含解码后、统一斜杠后及折叠规范化后三种形态的路径对象
     * @throws IllegalArgumentException 百分号编码非法或解码后的路径无法构成合法 URI 时抛出
     */
    public static PathForms decodeAndNormalizePath(String rawPath) {
        // 1. 循环执行 UTF-8 URL 解码直至不再变化，同时保护字面量加号不被替换为空格
        String decoded = rawPath;
        String previous;
        do {
            previous = decoded;
            decoded = URLDecoder.decode(decoded.replace("+", "%2B"), StandardCharsets.UTF_8);
        } while (!decoded.equals(previous) && decoded.contains("%"));

        // 2. 统一将反斜杠转为正斜杠，再通过 URI.normalize() 折叠 "." 与 ".." 相对路径段
        String slashNormalized = decoded.replace('\\', '/');
        String normalized = URI.create("/" + slashNormalized.replaceFirst("^/+", "")).normalize().getPath();
        return new PathForms(decoded, slashNormalized, normalized);
    }

    /**
     * 路径规范化多阶段结果记录 - 保存同一路径在不同清洗阶段的形态
     *
     * @param decoded         逐层解码后的路径（保留原始斜杠方向）
     * @param slashNormalized 统一将反斜杠替换为正斜杠后的路径
     * @param normalized      折叠相对路径段后的规范绝对路径
     */
    public record PathForms(String decoded, String slashNormalized, String normalized) {
    }

    /**
     * 强制校验用户头像地址合法性
     * 校验失败时直接抛出业务异常且不回显原始输入地址。
     *
     * @param value 待校验的头像地址，可为 null
     * @throws BusinessException 头像地址不符合公开 HTTP(S) 规范时抛出 400 校验异常
     */
    public static void requireValid(String value) {
        if (!valid(value)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_AVATAR_URL);
        }
    }
}

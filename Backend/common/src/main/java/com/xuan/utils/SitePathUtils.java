package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * 访问路径工具，统计只保存站内路径，来源地址去掉查询参数和 # 片段。
 */
public final class SitePathUtils {

    private SitePathUtils() {
    }

    /**
     * 检查站内路径，先去掉查询参数和 # 片段，再拒绝外部地址、反斜杠、控制字符和非法跳转路径。
     *
     * @param value 待校验的页面路径
     * @return 去掉查询参数和片段的站内路径
     */
    public static String path(String value) {
        try {
            // 1. 解析路径并拒绝外部地址、带主机段或非根路径输入。
            URI uri = new URI(value);
            String path = uri.getPath();
            if (uri.isAbsolute() || uri.getRawAuthority() != null || path == null || !path.startsWith("/")) {
                throw new IllegalArgumentException();
            }

            // 2. 拒绝非法字符、连续斜杠和未规范化的相对跳转路径。
            boolean hasIllegalChars = path.contains("\\")
                    || path.contains("%")
                    || path.contains("?")
                    || path.contains("#")
                    || path.contains("//")
                    || path.codePoints().anyMatch(Character::isISOControl);
            if (hasIllegalChars || !new URI(null, null, path, null).normalize().getPath().equals(path)) {
                throw new IllegalArgumentException();
            }
            return path;
        } catch (URISyntaxException | IllegalArgumentException error) {
            throw invalid();
        }
    }

    /**
     * 保存访问来源时只保留协议、主机、端口和路径，不把登录票据或查询参数写入数据库。
     *
     * @param value 请求的来源地址
     * @return 清理后的来源地址
     */
    public static String referer(String value) {
        // 1. 排除空值和不符合策略的地址
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        if (!UrlUtils.valid(value)) {
            throw invalid();
        }
        // 2. 保留来源和路径，去掉查询串与片段
        try {
            URI uri = new URI(value);
            return new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), null,
                    null).toASCIIString();
        } catch (URISyntaxException error) {
            throw invalid();
        }
    }

    /**
     * 返回路径错误，不带可能含凭据的原始输入。
     */
    private static BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TRACKING_PATH);
    }
}

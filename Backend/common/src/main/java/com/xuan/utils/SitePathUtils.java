package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * 访问路径工具类 - 提供埋点站内页面路径规范化校验与来源地址脱敏裁剪能力
 * 仅允许保存干净的站内路径，来源地址（Referer）统一剔除查询参数和锚点，防止敏感票据或参数落库。
 */
public final class SitePathUtils {

    private SitePathUtils() {
    }

    /**
     * 校验并提取合法的站内页面路径
     * 自动剥离查询参数和 # 片段，同时拒绝绝对 URL、带主机段地址、编码字符、反斜杠、控制字符及未规范化相对跳转路径。
     *
     * @param value 客户端上报的页面路径字符串
     * @return 校验通过且不含查询串与锚点的规范站内路径
     * @throws BusinessException 路径格式非法或包含危险字符时抛出 400 校验异常
     */
    public static String path(String value) {
        try {
            // 1. 解析 URI 并拒绝绝对外部地址、包含主机段或非斜杠开头的路径
            URI uri = new URI(value);
            String path = uri.getPath();
            if (uri.isAbsolute() || uri.getRawAuthority() != null || path == null || !path.startsWith("/")) {
                throw new IllegalArgumentException();
            }

            // 2. 拒绝反斜杠、百分号编码、残余查询/锚点符、连续斜杠、控制字符以及未规范化路径段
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
     * 校验并脱敏访问来源地址（Referer）
     * 仅保留协议、主机、端口与路径，去除用户信息、查询参数与锚点，避免将登录票据等敏感参数写入统计表。
     *
     * @param value 请求上报的来源地址，可为 null
     * @return 清理后的 ASCII 格式来源地址；入参为 null 时返回 null
     * @throws BusinessException 来源地址不符合公开 HTTP(S) URL 规范时抛出 400 校验异常
     */
    public static String referer(String value) {
        // 1. 允许来源为空，非空时先通过通用外部 URL 合法性校验
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        if (!UrlUtils.valid(value)) {
            throw invalid();
        }
        // 2. 重建仅含协议、主机、端口与路径的 URI，剔除查询参数与锚点
        try {
            URI uri = new URI(value);
            return new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), null,
                    null).toASCIIString();
        } catch (URISyntaxException error) {
            throw invalid();
        }
    }

    /**
     * 构造统一的路径校验失败业务异常
     * 不回显可能包含敏感凭据的客户端原始输入。
     *
     * @return 400 状态码的路径非法业务异常
     */
    private static BusinessException invalid() {
        return new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TRACKING_PATH);
    }
}

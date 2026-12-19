package com.xuan.support;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.utils.IdUtils;
import com.xuan.utils.UrlUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 音乐附件工具，整理封面、音频和歌词地址，只从本站文件路径提取引用。
 */
@Component
@RequiredArgsConstructor
public class MusicAttachmentResolver {

    private static final Pattern MUSIC_FILE = Pattern.compile(
            "/api/v1/blog/music/files/([1-9][0-9]{0,18})/content");

    private final FileUrlResolver fileUrlResolver;

    /**
     * 整理音乐文件地址，只保存本站读取路径或外部 HTTP(S) 地址，不公开私有存储直链。
     *
     * @param value 待检查的音乐地址
     * @return 可持久化的音乐地址
     */
    public String normalizeUrl(String value) {
        if (value == null) {
            return null;
        }
        try {
            // 1. 站内音乐附件校验编号后只保留路径
            URI uri = URI.create(value);
            String path = uri.getRawPath();
            boolean local = uri.getHost() == null || fileUrlResolver.siteOrigin(uri);
            Matcher match = MUSIC_FILE.matcher(path == null ? "" : path);
            if (local && match.matches()
                    && (value.equals(path) || UrlUtils.valid(value))
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                IdUtils.parse(match.group(1));
                return path;
            }
            // 2. 其他链接须符合外链规则且不指向附件
            if (fileUrlResolver.attachmentPath(value) == null && UrlUtils.valid(value)) {
                return value;
            }
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
        throw invalid();
    }

    /**
     * 从音乐文件路径获取文件 ID，外部地址不算本站文件引用。
     *
     * @param value 待检查的音乐地址
     * @return 本站音乐文件 ID，外部地址为 null
     */
    public Long fileId(String value) {
        if (value == null) {
            return null;
        }
        Matcher match = MUSIC_FILE.matcher(value);
        return match.matches() ? IdUtils.parse(match.group(1)) : null;
    }

    /**
     * 返回附件地址错误，不带原 URL、存储路径或私密文件的存在信息。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MUSIC_FILE_URL);
    }
}

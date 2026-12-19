package com.xuan.policy;

import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.exception.BusinessException;
import org.springframework.http.HttpStatus;

/** 根据文件类型确定上传用途。 */
public final class FileUploadUsagePolicy {

    private FileUploadUsagePolicy() {
    }

    /**
     * 校验指定用途是否与文件类型匹配，未指定时返回该类型的默认用途。
     *
     * @param usage 文件用途
     * @param mimeType 文件媒体类型
     * @return 校验后的上传用途
     */
    public static String resolve(String usage, String mimeType) {
        // 1. 按媒体类型确定默认用途
        String defaultUsage;
        if (mimeType.startsWith("image/")) {
            defaultUsage = "IMAGE";
        } else if (mimeType.startsWith("audio/")) {
            defaultUsage = "SONG";
        } else if ("text/plain".equals(mimeType) || "application/json".equals(mimeType)) {
            defaultUsage = "LYRIC";
        } else {
            defaultUsage = "ATTACHMENT";
        }
        // 2. 显式指定用途时校验与文件类型的匹配性
        if (usage == null) {
            return defaultUsage;
        }
        boolean allowed = switch (usage) {
            case "ARTICLE_COVER", "ARTICLE_IMAGE", "MUSIC_COVER", "AVATAR", "LINK_AVATAR",
                 "EXPERIENCE_LOGO", "ICON" -> "IMAGE".equals(defaultUsage);
            default -> defaultUsage.equals(usage);
        };
        if (!allowed) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_UPLOAD_USAGE);
        }
        return usage;
    }
}

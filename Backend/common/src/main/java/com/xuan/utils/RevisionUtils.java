package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.HttpConstants;
import com.xuan.constant.RequestMessages;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 版本校验工具，版本为带引号的 SHA-256 值，必须先锁住记录再检查。
 */
public final class RevisionUtils {

    /** 带双引号的十六进制版本格式。 */
    private static final String REVISION_PATTERN = "\"[0-9a-f]{64}\"";
    /** 调用方未指定提示时使用的版本冲突文案。 */
    private static final String DEFAULT_CONFLICT_MESSAGE = RequestMessages.RECORD_REVISION_CONFLICT;

    private RevisionUtils() {
    }

    /**
     * 为参与版本计算的内容生成可直接写入 X-Revision 的摘要。
     *
     * @param content 按业务约定顺序拼接或序列化的内容
     * @return 带双引号的 SHA-256 十六进制摘要
     */
    public static String formatDigest(String content) {
        return "\"" + TokenUtils.digest(content) + "\"";
    }

    /**
     * 检查编辑版本，使用默认冲突提示。
     *
     * @param expected 当前数据库记录计算出的版本
     * @param supplied 客户端提交的版本
     */
    public static void check(String expected, String supplied) {
        check(expected, supplied, DEFAULT_CONFLICT_MESSAGE);
    }

    /**
     * 检查编辑版本，分别处理未传、格式错误和版本过期，不用审计时间充当版本。
     *
     * @param expected 当前数据库记录计算出的版本
     * @param supplied 客户端提交的版本
     * @param conflictMessage 版本冲突时返回给页面的提示文案
     */
    public static void check(String expected, String supplied, String conflictMessage) {
        // 1. 缺失版本返回 428，提示页面先加载最新详情。
        if (ObjectUtil.isNull(supplied)) {
            throw new BusinessException(HttpConstants.STATUS_PRECONDITION_REQUIRED, ErrorCode.PRECONDITION_REQUIRED, RequestMessages.REVISION_REQUIRED);
        }

        // 2. 格式不符合带引号的 64 位十六进制摘要时返回 400。
        if (!supplied.matches(REVISION_PATTERN)) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCode.VALIDATION_ERROR, RequestMessages.REVISION_INVALID);
        }

        // 3. 与当前锁内记录版本不一致时返回 412，避免覆盖他人修改。
        if (!expected.equals(supplied)) {
            throw new BusinessException(HttpServletResponse.SC_PRECONDITION_FAILED, ErrorCode.REVISION_CONFLICT, conflictMessage);
        }
    }
}

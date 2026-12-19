package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;

/**
 * id校验工具，路径、查询和 JSON 参数都使用正十进制字符串。
 */
public final class IdUtils {

    private IdUtils() {
    }

    /**
     * 将字符串 ID 转为 Long，未传时返回 null，包含符号、前导零或超出范围时报错。
     *
     * @param value 待解析的十进制 ID
     * @return 解析后的 ID，未传时返回 null
     */
    public static Long parse(String value) {
        // 1. 先检查空值和正整数字面格式
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.valueOf(value);
            } catch (NumberFormatException exception) {
                throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.RECORD_ID_OUT_OF_RANGE);
            }
        }
        // 2. 格式错误和数值溢出统一报参数错误
        throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.RECORD_ID_INVALID);
    }
}

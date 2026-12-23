package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;

/**
 * ID 工具类 - 提供业务主键十进制字符串的格式校验与长整型解析能力
 * 统一规范路径参数、查询参数及 JSON 请求体中的正整数 ID 文本，拒绝正负号、前导零和越界数值。
 */
public final class IdUtils {

    private IdUtils() {
    }

    /**
     * 将正十进制字符串 ID 解析为 Long 类型
     * 未传（null）时直接返回 null；包含非数字字符、符号或前导零时抛出格式错误，超出 Long 上限时抛出范围错误。
     *
     * @param value 待解析的十进制 ID 字符串
     * @return 解析得到的正长整型 ID；入参为 null 时返回 null
     * @throws BusinessException ID 格式非法或超出 Long 最大值时抛出 400 校验异常
     */
    public static Long parse(String value) {
        // 1. 未传值时返回 null，交由上层按可选或必填语义处理
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        // 2. 校验纯正整数字面量（不允许前导零且最多 19 位）并尝试转为 Long
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.valueOf(value);
            } catch (NumberFormatException exception) {
                throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.RECORD_ID_OUT_OF_RANGE);
            }
        }
        // 3. 格式不符合规范统一抛出无效 ID 校验异常
        throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.RECORD_ID_INVALID);
    }
}

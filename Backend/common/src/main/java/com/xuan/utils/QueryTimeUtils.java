package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import jakarta.servlet.http.HttpServletResponse;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 查询时间工具，使用 UTC 毫秒时间，拒绝超出数据库 DATETIME 范围的值。
 */
public final class QueryTimeUtils {

    private QueryTimeUtils() {
    }

    /**
     * 将接口时间转为数据库 UTC 时间，不使用本地时区。
     *
     * @param value 精确到毫秒的 UTC 时间字符串
     * @return 对应的 UTC 时间，未传时返回 null
     */
    public static LocalDateTime parse(String value) {
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        try {
            // 1. 先核对时间文本格式
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z")) {
                throw new IllegalArgumentException();
            }
            // 2. 转换为标准时间后检查年份范围
            LocalDateTime result = LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
            if (result.getYear() < 1000 || result.getYear() > 9999) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (IllegalArgumentException | DateTimeException error) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TIME);
        }
    }

    /**
     * 检查查询时间范围，包含开始时刻、不包含结束时刻，可以只传一端。
     *
     * @param begin 起始时间（含）
     * @param end 结束时间（不含）
     */
    public static void requireRange(LocalDateTime begin, LocalDateTime end) {
        if (ObjectUtil.isNotNull(begin) && ObjectUtil.isNotNull(end) && !begin.isBefore(end)) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TIME_RANGE);
        }
    }
}

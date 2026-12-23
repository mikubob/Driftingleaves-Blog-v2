package com.xuan.utils;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 查询时间工具类 - 提供接口 UTC 毫秒时间字符串解析与半开时间区间校验能力
 * 统一将查询时间转换为数据库 UTC LocalDateTime，并拒绝超出 MySQL DATETIME 年份范围的值。
 */
public final class QueryTimeUtils {

    private QueryTimeUtils() {
    }

    /**
     * 将精确到毫秒的 UTC ISO-8601 时间字符串解析为数据库 UTC LocalDateTime
     * 严格要求 yyyy-MM-dd'T'HH:mm:ss.SSS'Z' 格式且年份在 1000 至 9999 之间，不依赖 JVM 本地时区。
     *
     * @param value 精确到毫秒的 UTC 时间字符串（如 2026-01-01T00:00:00.000Z）
     * @return 对应的 UTC LocalDateTime；入参为 null 时返回 null
     * @throws BusinessException 时间格式错误、日期不存在或年份超出数据库范围时抛出 400 校验异常
     */
    public static LocalDateTime parse(String value) {
        if (ObjectUtil.isNull(value)) {
            return null;
        }
        try {
            // 1. 校验时间字符串严格匹配 UTC 毫秒 ISO-8601 格式
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z")) {
                throw new IllegalArgumentException();
            }
            // 2. 按 UTC 偏移转换为 LocalDateTime 并校验年份处于数据库 DATETIME 合法区间
            LocalDateTime result = LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
            if (result.getYear() < 1000 || result.getYear() > 9999) {
                throw new IllegalArgumentException();
            }
            return result;
        } catch (IllegalArgumentException | DateTimeException error) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TIME);
        }
    }

    /**
     * 校验查询起止时间范围的先后顺序
     * 区间采用左闭右开语义 [begin, end)，支持仅传单端时间；两端均传入时要求 begin 严格早于 end。
     *
     * @param begin 查询起始时间（含），可为 null
     * @param end   查询结束时间（不含），可为 null
     * @throws BusinessException 起止时间均非空且开始时间不早于结束时间时抛出 400 校验异常
     */
    public static void requireRange(LocalDateTime begin, LocalDateTime end) {
        if (ObjectUtil.isNotNull(begin) && ObjectUtil.isNotNull(end) && !begin.isBefore(end)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_TIME_RANGE);
        }
    }
}

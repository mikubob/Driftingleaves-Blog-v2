package com.xuan.result;

import java.util.function.Function;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

/**
 * 分页响应，保留请求页码，总数等 BIGINT 使用十进制字符串。
 *
 * @param <T> 记录类型
 * @param page 请求页码
 * @param pageSize 每页条数
 * @param total 总记录数的十进制字符串
 * @param totalPages 总页数的十进制字符串
 * @param records 当前页记录
 */
public record PageResult<T>(int page, int pageSize, String total, String totalPages, List<T> records) {

    /**
     * 转换数据库分页结果，超出末页时保留原页码并返回空列表。
     *
     * @param <T> 记录类型
     * @param page 数据库分页结果
     * @return 分页响应
     */
    public static <T> PageResult<T> from(IPage<T> page) {
        return new PageResult<>(Math.toIntExact(page.getCurrent()), Math.toIntExact(page.getSize()),
                Long.toString(page.getTotal()),
                Long.toString(page.getPages()), List.copyOf(page.getRecords()));
    }

    /** 保留分页信息，仅转换当前页记录。 */
    public <V> PageResult<V> map(Function<T, V> convert) {
        return new PageResult<>(page, pageSize, total, totalPages, records.stream().map(convert).toList());
    }
}

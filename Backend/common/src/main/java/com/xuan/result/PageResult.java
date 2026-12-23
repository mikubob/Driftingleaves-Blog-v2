package com.xuan.result;

import java.util.function.Function;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

/**
 * 分页结果响应类 - 统一封装列表查询的分页元信息与当前页记录集合
 * 保留客户端请求的页码，并将总条数、总页数等长整型统计值序列化为十进制字符串以避免前端精度丢失。
 *
 * @param <T>        当前页记录类型
 * @param page       当前请求页码（从 1 开始）
 * @param pageSize   每页展示条数
 * @param total      总记录数的十进制字符串表示
 * @param totalPages 总页数的十进制字符串表示
 * @param records    当前页不可变记录列表
 */
public record PageResult<T>(int page, int pageSize, String total, String totalPages, List<T> records) {

    /**
     * 将 MyBatis-Plus 分页对象转换为统一分页响应
     * 当请求页码超出总页数时保留原页码并返回空记录列表。
     *
     * @param <T>  记录元素类型
     * @param page 数据库查询返回的 IPage 分页结果
     * @return 标准化分页响应对象
     */
    public static <T> PageResult<T> from(IPage<T> page) {
        return new PageResult<>(Math.toIntExact(page.getCurrent()), Math.toIntExact(page.getSize()),
                Long.toString(page.getTotal()),
                Long.toString(page.getPages()), List.copyOf(page.getRecords()));
    }

    /**
     * 保留原分页元信息并将当前页记录逐条转换为目标视图类型
     *
     * @param <V>     转换后的目标记录类型
     * @param convert 单条记录转换函数
     * @return 记录类型转换后的新分页响应对象
     */
    public <V> PageResult<V> map(Function<T, V> convert) {
        return new PageResult<>(page, pageSize, total, totalPages, records.stream().map(convert).toList());
    }
}

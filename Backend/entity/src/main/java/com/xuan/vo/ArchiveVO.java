package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 文章归档视图对象 - 用于封装返回给前端的按月文章归档统计数据
 * 按 UTC 月份统计并返回该月符合公开条件的文章数量，适用于前台文章归档页展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArchiveVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 归档月份（UTC 月份）
     */
    private String month;

    /**
     * 该月公开文章数
     */
    private Long articleCount;
}

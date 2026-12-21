package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 文件对象不能跨项回滚，逐项报告结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BatchFileResultsVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 批量处理结果列表
    private List<Item> results;

    /**
     * 一个文件的实际执行结果，失败不掩盖其他文件已经成功。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        // 主键ID
        private Long id;

        // HTTP状态码
        private int httpStatus;

        // 状态码
        private String code;

        // 提示信息
        private String msg;
    }
}

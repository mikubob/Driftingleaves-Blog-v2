package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 批量文件操作结果视图对象 - 用于封装返回给前端的批量文件逐项执行结果数据
 * 因文件对象不能跨项回滚，通过结果列表逐项报告每个文件的执行状态与提示信息，适用于后台文件批量操作场景。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BatchFileResultsVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 批量处理逐项结果列表
     */
    private List<Item> results;

    /**
     * 单文件操作结果内嵌视图对象 - 用于封装单个文件的实际执行结果
     * 单项失败不会掩盖其他文件已成功的结果。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * 文件主键 ID
         */
        private Long id;

        /**
         * HTTP 状态码
         */
        private int httpStatus;

        /**
         * 业务状态码
         */
        private String code;

        /**
         * 结果提示信息
         */
        private String msg;
    }
}

package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台评论查询请求参数对象 - 封装后台评论管理列表的筛选与分页条件
 * 继承个人评论查询参数，补充用户 ID 与父级评论 ID 筛选；parentId 为 0 时仅查根评论，未传时保持平铺分页，userId 不会扩大当前账号可见的文章范围，适用于后台评论分页查询接口
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class CommentAdminQueryDTO extends CommentOwnQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论用户 ID
     */
    private String userId;

    /**
     * 父级评论 ID（仅支持传 0 筛选根评论，省略时查询全部层级）
     */
    @Pattern(regexp = "0")
    private String parentId;
}

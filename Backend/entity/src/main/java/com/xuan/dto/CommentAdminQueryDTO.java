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
 * 查询后台评论，parentId 为0时查根节点，未传时保留平铺分页；userId 不扩大文章范围。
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

    // 用户ID
    private String userId;

    // 用 0 筛选根节点，省略时查询全部层级。
    @Pattern(regexp = "0")
    private String parentId;
}

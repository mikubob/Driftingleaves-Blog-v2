package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 分页查询根评论、根留言或同一讨论的回复。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class DiscussionPublicQueryDTO extends DiscussionPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 父级ID
    private String parentId;
}

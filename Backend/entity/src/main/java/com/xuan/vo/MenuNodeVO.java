package com.xuan.vo;

import com.xuan.entity.SysMenu;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.util.List;

/**
 * 菜单树数据，后台保留全部状态，本人菜单仅保留已授权且全部上级有效的节点，按钮不生成路由。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MenuNodeVO extends MenuVO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 权限编码
    private String permissionCode;

    // 子级列表
    private List<MenuNodeVO> children;

    /** 仅复制响应模型声明的字段。 */
    public static MenuNodeVO from(SysMenu row, List<MenuNodeVO> children) {
        if (row == null) {
            return null;
        }
        MenuNodeVO result = new MenuNodeVO();
        BeanUtils.copyProperties(row, result);
        result.setChildren(children);
        return result;
    }
}

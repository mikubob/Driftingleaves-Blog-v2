package com.xuan.controller.admin;

import java.net.URI;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.Result;
import com.xuan.service.IMenuService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端菜单接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/menus")
@RequiredArgsConstructor
public class MenuController {

    private final IMenuService menuService;

    /**
     * 查询菜单排序
     *
     * @param parentId 父菜单 ID
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("sys:menu:update")
    public Result<List<ManualOrderRow>> manualOrder(@RequestParam(required = false) String parentId) {
        log.info("查询菜单排序");
        return Result.ok(menuService.manualOrder(IdUtils.parse(parentId)));
    }

    /**
     * 保存菜单排序
     *
     * @param parentId 父菜单 ID
     * @param body 调整后的完整顺序
     * @return 成功结果
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("sys:menu:update")
    public Result<Void> saveManualOrder(@RequestParam(required = false) String parentId,
            @Valid @RequestBody ManualOrderDTO body) {
        log.info("保存菜单排序");
        menuService.saveManualOrder(IdUtils.parse(parentId), body.ids());
        return Result.ok(null);
    }

    /**
     * 查询完整后台菜单树
     *
     * @return 菜单树列表
     */
    @GetMapping
    @SaCheckPermission("sys:menu:query")
    public Result<List<MenuNodeVO>> tree() {
        log.info("查询后台菜单树");
        List<MenuNodeVO> menuTree = menuService.tree();
        return Result.ok(menuTree);
    }

    /**
     * 根据 ID 查询菜单详情
     *
     * @param menuId 菜单 ID
     * @return 菜单详情
     */
    @GetMapping("/{menuId}")
    @SaCheckPermission("sys:menu:query")
    public Result<MenuVO> detail(@PathVariable String menuId) {
        log.info("根据 ID 查询菜单详情: menuId={}", menuId);
        return Result.ok(menuService.detail(IdUtils.parse(menuId)));
    }

    /**
     * 新增菜单
     *
     * @param body 菜单创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("sys:menu:create")
    public ResponseEntity<Result<MenuVO>> create(@Valid @RequestBody MenuCreateDTO body) {
        log.info("新增菜单: menuCode={}", body.getMenuCode());
        MenuVO menu = menuService.create(body);
        String location = "/api/v1/admin/menus/" + menu.getMenuId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(menu));
    }

    /**
     * 根据 ID 更新菜单
     *
     * @param menuId 菜单 ID
     * @param body 菜单更新参数
     * @return 更新后的菜单详情
     */
    @PutMapping("/{menuId}")
    @SaCheckPermission("sys:menu:update")
    public Result<MenuVO> update(@PathVariable String menuId,
            @Valid @RequestBody MenuUpdateDTO body) {
        log.info("更新菜单: menuId={}", menuId);
        return Result.ok(menuService.update(IdUtils.parse(menuId), body));
    }

    /**
     * 批量修改菜单状态
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("sys:menu:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改菜单状态: count={}, status={}", body.getIds().size(), body.getStatus());
        menuService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除菜单
     *
     * @param body 批量操作参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:menu:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除菜单: count={}", body.getIds().size());
        menuService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}

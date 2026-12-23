package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.result.Result;
import com.xuan.service.IMenuService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ManualOrderVO;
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

import java.net.URI;
import java.util.List;

/**
 * 后台菜单管理端前端控制器 - 提供后台菜单管理相关的 REST API 接口
 * 包含同级菜单排序查询与保存、完整菜单树获取、菜单详情查询、新增、编辑、批量状态变更及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/menus")
@RequiredArgsConstructor
public class MenuController {

    private final IMenuService menuService;

    /**
     * 查询菜单排序列表
     * 此接口用于后台获取指定父菜单下子菜单（或顶级菜单）的手动排序序列，需具备菜单更新权限
     *
     * @param parentId 父菜单主键 ID 字符串，为空时查询顶级菜单排序
     * @return 封装后的菜单排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("sys:menu:update")
    public Result<List<ManualOrderVO>> manualOrder(@RequestParam(required = false) String parentId) {
        log.info("查询菜单排序");
        return Result.ok(menuService.manualOrder(IdUtils.parse(parentId)));
    }

    /**
     * 保存菜单排序
     * 此接口用于持久化指定父菜单下同级菜单调整后的完整显示顺序，需具备菜单更新权限
     *
     * @param parentId 父菜单主键 ID 字符串，为空时表示调整顶级菜单顺序
     * @param body 手动排序提交参数（包含按新顺序排列的同级菜单 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("sys:menu:update")
    public Result<Void> saveManualOrder(@RequestParam(required = false) String parentId,
            @Valid @RequestBody ManualOrderDTO body) {
        log.info("保存菜单排序");
        menuService.saveManualOrder(IdUtils.parse(parentId), body.getIds());
        return Result.ok(null);
    }

    /**
     * 查询完整后台菜单树
     * 此接口用于后台菜单管理页加载全量树形菜单结构（含启用与禁用节点），需具备菜单查询权限
     *
     * @return 封装后的树形菜单节点列表
     */
    @GetMapping
    @SaCheckPermission("sys:menu:query")
    public Result<List<MenuNodeVO>> tree() {
        log.info("查询后台菜单树");
        return Result.ok(menuService.tree());
    }

    /**
     * 根据 ID 查询菜单详情
     * 此接口用于后台获取单个菜单节点的路由、图标、权限编码及状态详情，需具备菜单查询权限
     *
     * @param menuId 菜单主键 ID 字符串
     * @return 封装后的菜单详情对象
     */
    @GetMapping("/{menuId}")
    @SaCheckPermission("sys:menu:query")
    public Result<MenuVO> detail(@PathVariable String menuId) {
        log.info("根据 ID 查询菜单详情: menuId={}", menuId);
        return Result.ok(menuService.detail(IdUtils.parse(menuId)));
    }

    /**
     * 新增后台菜单
     * 此接口用于后台创建新的菜单或目录节点，成功后返回 201 状态码及新资源 Location 响应头，需具备菜单创建权限
     *
     * @param body 菜单创建参数（包含菜单编码、名称、路径、父节点等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建菜单详情
     */
    @PostMapping
    @SaCheckPermission("sys:menu:create")
    public ResponseEntity<Result<MenuVO>> create(@Valid @RequestBody MenuCreateDTO body) {
        log.info("新增菜单: menuCode={}", body.getMenuCode());
        // 1. 新增后台菜单记录
        MenuVO menu = menuService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/menus/" + menu.getMenuId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(menu));
    }

    /**
     * 根据 ID 更新菜单
     * 此接口用于后台修改指定菜单节点的名称、路由、图标或层级属性，需具备菜单更新权限
     *
     * @param menuId 菜单主键 ID 字符串
     * @param body 菜单更新参数
     * @return 封装后的更新完成菜单详情对象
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
     * 此接口用于后台批量启用或停用指定菜单节点的可见与可用状态，需具备菜单更新权限
     *
     * @param body 批量二值状态变更参数（包含菜单 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台批量移除指定的菜单节点记录，需具备菜单删除权限
     *
     * @param body 批量操作参数（包含待删除的菜单 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:menu:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除菜单: count={}", body.getIds().size());
        menuService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}

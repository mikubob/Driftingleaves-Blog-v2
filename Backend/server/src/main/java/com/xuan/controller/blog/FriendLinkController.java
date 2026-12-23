package com.xuan.controller.blog;

import com.xuan.dto.LinkApplicationDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IFriendLinkService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.LinkPublicVO;
import com.xuan.vo.LinkVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * 友情链接前端控制器 - 提供博客端公开友链展示与本人友链申请相关的 REST API 接口
 * 面向博客前台访客及已登录用户，提供公开友链分页列表以及个人友链申请的查询、提交与删除功能
 */
@Slf4j
@RestController("publicFriendLinkController")
@RequestMapping("/blog")
@RequiredArgsConstructor
public class FriendLinkController {

    private final IFriendLinkService friendLinkService;

    /**
     * 分页查询公开友情链接列表
     * 此接口用于博客前台友链页分页获取已审核通过且公开展示的友情链接集合
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开友链分页数据 {@link PageResult}（元素为 {@link LinkPublicVO}）
     */
    @GetMapping("/links")
    public Result<PageResult<LinkPublicVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询公开友情链接列表");
        return Result.ok(friendLinkService.publicLinks(query));
    }

    /**
     * 查询当前用户的友链申请
     * 此接口用于博客前台已登录用户查看自己最近一次提交的友链申请记录及审核状态
     *
     * @return 统一响应结果，包含本人友链申请视图 {@link LinkVO}，尚未提交申请时数据为 null
     */
    @GetMapping("/me/link-application")
    public Result<LinkVO> application() {
        log.info("查询本人友链申请");
        BlogFriendLink application = friendLinkService.ownApplication();
        return Result.ok(LinkVO.from(application));
    }

    /**
     * 提交本人友链申请
     * 此接口用于博客前台已登录用户以 JSON 格式提交新的友情链接申请，成功后返回 HTTP 201 及资源地址
     *
     * @param body 友链申请参数对象，包含站点名称、链接地址、头像与简介等信息
     * @return HTTP 201 响应，包含 Location 响应头及新建申请记录视图 {@link LinkVO}
     */
    @PostMapping(path = "/me/link-application", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Result<LinkVO>> apply(@Valid @RequestBody LinkApplicationDTO body) {
        log.info("提交本人友链申请");
        // 1. 提交当前用户的友链申请并保存记录
        BlogFriendLink application = friendLinkService.submitApplication(body);
        // 2. 构造资源地址并返回 201 创建响应
        String location = "/api/v1/blog/me/link-application";
        return ResponseEntity.created(URI.create(location)).body(Result.ok(LinkVO.from(application)));
    }

    /**
     * 删除本人的友链申请
     * 此接口用于博客前台已登录用户撤销并删除自己名下指定的友链申请记录
     *
     * @param linkId 待删除的友链申请主键 ID 字符串
     * @return 统一响应结果，删除成功时数据为 null
     */
    @DeleteMapping("/me/link-application/{linkId}")
    public Result<Void> deleteApplication(@PathVariable String linkId) {
        log.info("删除本人友链申请: linkId={}", linkId);
        friendLinkService.deleteOwnApplication(IdUtils.parse(linkId));
        return Result.ok(null);
    }
}

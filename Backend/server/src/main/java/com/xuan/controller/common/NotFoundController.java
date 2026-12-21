package com.xuan.controller.common;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.context.WebSession;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.Result;
import com.xuan.utils.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 前端 404 上报接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class NotFoundController {

    private final RateLimitConfiguration rateLimits;
    private final AuthProperties authProperties;
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 上报前端 404 访问记录
     *
     * @param request 当前 HTTP 请求
     * @return 成功结果
     * @throws IOException 读取请求流失败时抛出
     */
    @PostMapping({"/blog/security/not-found", "/admin/security/not-found"})
    public Result<Void> report(HttpServletRequest request) throws IOException {
        log.info("上报前端 404 访问: path={}", request.getServletPath());
        // 1. 按接口路径确定站点，只接受该站点发起的上报。
        WebSession side = WebSession.forPath(request.getServletPath());
        String expectedOrigin = publicSiteProperties.origin(side.site());
        if (!expectedOrigin.equals(request.getHeader(HttpHeaders.ORIGIN))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(),
                    ErrorCodeConstant.FORBIDDEN, MessageConstant.NOT_FOUND_REPORT_ORIGIN_FORBIDDEN);
        }

        // 2. 上报请求不能包含查询参数或请求体。
        if (request.getQueryString() != null || request.getInputStream().read() != -1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                    ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.NOT_FOUND_REPORT_INPUT_NOT_ALLOWED);
        }

        // 3. 根据可信代理配置解析客户端 IP，再累计该 IP 的 404 次数。
        String clientIp = IpUtils.clientIp(request, authProperties.getTrustedProxies());
        rateLimits.recordNotFound(clientIp);
        return Result.ok(null);
    }
}

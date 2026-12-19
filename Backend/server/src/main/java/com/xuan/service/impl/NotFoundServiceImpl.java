package com.xuan.service.impl;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.NotFoundRateLimiter;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.security.WebSession;
import com.xuan.service.INotFoundService;
import com.xuan.utils.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;

/**
 * 校验前端 404 上报请求，按客户端 IP 统计次数。
 */
@Service
@RequiredArgsConstructor
public class NotFoundServiceImpl implements INotFoundService {

    private final NotFoundRateLimiter notFoundRateLimiter;
    private final AuthProperties authProperties;
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 确认请求来自对应站点，且无查询参数和请求体后，累计该 IP 的 404 次数。
     *
     * @param request 当前 HTTP 请求
     * @throws IOException 读取请求流失败时抛出
     */
    @Override
    public void report(HttpServletRequest request) throws IOException {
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
        notFoundRateLimiter.record(clientIp);
    }
}

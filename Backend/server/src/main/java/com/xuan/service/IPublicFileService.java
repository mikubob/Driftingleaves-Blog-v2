package com.xuan.service;

import java.util.Map;
import java.util.Set;

/** 根据公开响应中的站内地址批量生成 CDN 直链。 */
public interface IPublicFileService {

    /** 仅返回仍可公开访问的 OSS 文件，其他地址保持原样。 */
    Map<String, String> publicUrls(Set<String> urls);
}

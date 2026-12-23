/**
 * 简历个人资料与社交链接接口模块 - 负责读取头部基础资料及公开外链
 * 对服务端返回的个人资料、头像、主页、GitHub 地址以及社交跳转链接进行严格格式与安全协议校验。
 */
import { assertResponse, isSafeSocialUrl, isSafeUrl, request } from '../utils/request.js'

/**
 * 获取公开个人资料
 *
 * 当站长尚未配置公开资料时返回 null；存在资料时校验昵称及外链安全性，
 * 并仅保留简历头部展示所需字段。
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object|null>} 未配置时返回 null
 */
export async function getProfile(signal) {
  // 1. 请求公开个人资料，未配置时直接返回 null
  const data = await request('/cv/profile', signal)
  if (data === null) {
    return null
  }
  // 2. 校验基础对象结构、非空昵称以及头像/网站/GitHub 链接安全性
  assertResponse(
    typeof data === 'object' &&
      !Array.isArray(data) &&
      typeof data.nickname === 'string' &&
      data.nickname.trim().length > 0 &&
      (data.avatar == null || isSafeUrl(data.avatar)) &&
      (data.website == null || isSafeUrl(data.website)) &&
      (data.githubUrl == null || isSafeUrl(data.githubUrl))
  )
  // 3. 提取简历头部展示字段并补齐可选字段默认值
  const {
    nickname,
    tagline = '',
    avatar = null,
    website = null,
    publicEmail = null,
    githubUrl = null
  } = data
  return { nickname, tagline, avatar, website, publicEmail, githubUrl }
}

/**
 * 读取可见社交链接并校验跳转地址安全性
 *
 * 校验列表结构、字符串 ID、非空名称以及 http(s)/mailto 协议安全性，防止危险协议注入。
 *
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<object[]>} 按接口顺序排列的链接
 */
export async function getSocialLinks(signal) {
  // 1. 获取简历端公开社交链接列表
  const data = await request('/cv/social-links', signal)
  // 2. 逐项校验 ID 类型、非空名称以及跳转链接协议安全性
  assertResponse(
    Array.isArray(data) &&
      data.every(
        (item) =>
          item &&
          typeof item.socialId === 'string' &&
          typeof item.name === 'string' &&
          item.name.trim().length > 0 &&
          isSafeSocialUrl(item.url)
      )
  )
  // 3. 过滤排序字段，仅保留前端渲染所需字段
  return data.map(({ socialId, name, icon = null, url }) => ({ socialId, name, icon, url }))
}

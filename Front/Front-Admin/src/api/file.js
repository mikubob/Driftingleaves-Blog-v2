/**
 * 文件管理与上传接口模块 - 提供后台附件上传、公开展示图上传、音频元数据解析及文件地址生成接口
 * 负责在前端完成扩展名与体积预检，并与文件管理页、文章编辑器及音乐管理页协作处理站内媒体资源
 */
import { apiRoot, request } from '../utils/request.js'
import { deleteResourceBatch, getResourceDetail } from './resource.js'

/**
 * 文件管理资源基础路径
 */
export const resource = '/admin/files'

/**
 * 大文件上传请求超时时间（10 分钟）
 * 音频等大附件上传耗时较长，单独放宽超时阈值，避免中途被客户端中断
 */
const UPLOAD_TIMEOUT_MS = 600000

/**
 * 查询站内音频文件已解析的内嵌元数据
 * 包含歌曲标题、歌手、专辑、时长与封面信息，供音乐编辑表单回填
 *
 * @param {string} fileId 站内音频文件 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 音频元数据响应数据
 */
export function getAudioMetadata(fileId, signal) {
  return request(`${resource}/${fileId}/audio-metadata`, { signal })
}

/**
 * 触发服务端重新解析指定音频文件的内嵌标签信息
 *
 * @param {string} fileId 站内音频文件 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 重新解析后的最新音频元数据响应数据
 */
export function reparseAudioMetadata(fileId, signal) {
  return request(`${resource}/${fileId}/audio-metadata/reparse`, {
    method: 'POST',
    signal
  })
}

/**
 * 查询单个文件记录的元数据详情
 *
 * @param {string} id 文件主键 ID
 * @param {AbortSignal} [signal] 请求取消信号
 * @returns {Promise<Object>} 文件详情响应数据
 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/**
 * 批量删除选中的文件记录
 *
 * @param {Object} body 包含待删除文件 ID 列表的请求体
 * @returns {Promise<Object>} 批量删除响应数据
 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/**
 * 提交附件上传表单并实时回传上传进度百分比
 *
 * @param {FormData} body 包含待上传文件与用途参数的表单对象
 * @param {Function} [onUploadProgress] 上传进度回调函数，接收 0~100 的整数百分比
 * @returns {Promise<Object>} 上传成功后的文件记录响应数据
 */
export function uploadAttachment(body, onUploadProgress) {
  return request(resource, { method: 'POST', body, onUploadProgress, timeout: UPLOAD_TIMEOUT_MS })
}

/**
 * 各类文件允许选择的扩展名白名单
 * 同时用于文件选择器的 accept 属性与上传前的本地格式预检
 */
export const fileAccept = {
  image: '.png,.jpg,.jpeg,.webp',
  audio: '.mp3,.wav,.ogg,.flac,.m4a,.aac,.opus',
  lyric: '.lrc,.txt,.json',
}

/**
 * 校验待上传文件的扩展名与体积并封装 FormData
 * 前端预检仅用于快速提示，真实文件内容与类型安全仍以服务端校验为准
 *
 * @param {File} file 待上传的本地文件对象
 * @param {string} kind 期望的文件分类（image、audio、lyric，为空时允许任意白名单分类）
 * @param {string} usage 业务用途标识（如 ARTICLE_IMAGE、SONG 等）
 * @returns {{ body: FormData, extension: string }} 组装好的上传表单与小写文件扩展名
 */
function prepareUpload(file, kind, usage) {
  // 1. 按文件名后缀识别实际类型，并与期望分类比对
  const extension = file.name.split('.').pop().toLowerCase()
  const actualKind = Object.keys(fileAccept).find((key) =>
    fileAccept[key].split(',').includes(`.${extension}`))
  if (!actualKind || (kind && actualKind !== kind)) {
    throw new Error('请选择 PNG/JPEG/WebP 图片、MP3/WAV/OGG/FLAC/M4A/AAC/Opus 音频或 LRC/TXT/JSON 歌词。')
  }

  // 2. 校验文件非空且不超过对应类型的大小上限（图片 10 MiB、音频 128 MiB、歌词 1 MiB）
  const limit = { image: 10, audio: 128, lyric: 1 }[actualKind] * 1024 * 1024
  if (!file.size || file.size > limit) {
    throw new Error('文件不能为空；图片限 10 MiB、音频限 128 MiB、歌词限 1 MiB。')
  }

  // 3. 构造 multipart 表单并按需附加业务用途字段
  const body = new FormData()
  body.append('file', file)
  if (usage) {
    body.append('usage', usage)
  }
  return { body, extension }
}

/**
 * 上传普通站内附件（图片、音频或歌词）
 * 先完成前端格式与体积检查，再调用附件接口上传并返回保存后的文件信息
 *
 * @param {File} file 待上传文件
 * @param {string} kind 期望文件分类（image、audio、lyric 或空）
 * @param {string} usage 文件业务用途标识
 * @param {Function} [onUploadProgress] 上传百分比回调
 * @returns {Promise<{ file: Object, extension: string }>} 服务端返回的文件信息与标准化扩展名
 */
export async function uploadFile(file, kind, usage, onUploadProgress) {
  // 1. 预检文件并构造上传表单
  const { body, extension } = prepareUpload(file, kind, usage)
  // 2. 上传至站内附件接口并返回文件数据与扩展名
  const { data } = await uploadAttachment(body, onUploadProgress)
  return { file: data, extension }
}

/**
 * 上传公开展示图片并返回可供前台直接访问的完整图片链接
 * 适用于头像、封面、友链图标等无需鉴权即可公开展示的图片场景
 *
 * @param {File} file 待上传的图片文件
 * @param {string} usage 图片业务用途标识
 * @param {Function} [onUploadProgress] 上传百分比回调
 * @returns {Promise<string>} 校验通过的 HTTP/HTTPS 公开图片地址
 */
export async function uploadDisplayImage(file, usage, onUploadProgress) {
  // 1. 强制按图片类型预检并构造上传表单
  const { body } = prepareUpload(file, 'image', usage)
  // 2. 提交至公开展示图接口并校验返回的链接协议合法
  const { data } = await request(`${resource}/display-images`, { method: 'POST', body, onUploadProgress, timeout: UPLOAD_TIMEOUT_MS })
  if (typeof data !== 'string' || !/^https?:\/\//i.test(data)) {
    throw new Error('未收到可用的图片地址，请在文件管理中检查上传结果。')
  }
  return data
}

/**
 * 生成后台私密文件读取接口路径
 * 该路径需要后台登录态鉴权，常用于文件管理与预览下载
 *
 * @param {string} id 文件主键 ID
 * @returns {string} 后台私密文件内容读取路径
 */
export function contentUrl(id) {
  return `${apiRoot}${resource}/${id}/content`
}

/**
 * 生成写入文章正文或音乐资料的公开附件访问路径
 * 后台预览时会再由预览工具按权限转换为后台鉴权地址，确保草稿或未公开资源也能正常预览
 *
 * @param {string} fileId 附件文件 ID
 * @param {string} [articleId] 所属文章 ID，省略时按音乐资源路径拼接
 * @returns {string} 公开访问格式的附件内容路径
 */
export function publicContentUrl(fileId, articleId) {
  const owner = articleId ? `articles/${articleId}` : 'music'
  return `${apiRoot}/blog/${owner}/files/${fileId}/content`
}

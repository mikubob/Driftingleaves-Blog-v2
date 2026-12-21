import { deleteResourceBatch, getResourceDetail, saveResource } from './resource.js'

export const resource = '/admin/music'
export const overrideFields = ['TITLE', 'ARTIST', 'ALBUM', 'DURATION', 'COVER', 'LYRIC']

/** 查询曲目详情，保留专辑、站内音频 ID、覆盖项。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 提交曲目资料和覆盖项。 */
export function save(id, body) {
  return saveResource(resource, id, body)
}

/** 批量删除音乐。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

import { getPage } from '../utils/request.js'

/** 分页获取音乐列表。 */
export function getMusicPage(params, signal) {
  return getPage('/blog/music', params, signal)
}

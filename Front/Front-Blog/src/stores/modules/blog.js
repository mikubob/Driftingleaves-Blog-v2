import { defineStore } from 'pinia'
import { reactive, ref } from 'vue'
import { getDirectoryPage } from '../../api/taxonomy.js'
import { getMusicPage } from '../../api/music.js'
import { getSocialLinks, getSiteProfile, getSiteStatistics, getSiteConfigs } from '../../api/site.js'

/**
 * 管理博客的公开配置和首页数据，供页面共用。
 * @param {import('pinia').Pinia} [pinia] 指定的状态管理实例
 * @returns {import('pinia').Store} 站点数据和加载方法
 */
export const useBlogStore = defineStore('blog', () => {
  const personalInfo = ref({})
  const report = ref({})
  const site = ref({})
  const categories = ref([])
  const tags = ref([])
  const musics = ref([])
  const socialLinks = ref([])
  const loaded = ref(false)
  const loadError = ref('')
  const optionalState = reactive({
    categories: { loading: false, error: '' },
    tags: { loading: false, error: '' },
    social: { loading: false, error: '' },
  })
  const initialized = new Set()
  const inflight = new Map()
  let musicPage = 1
  let pending

  /**
   * 按页读取完整列表，使用整数比较字符串总页数。
   * @param {Function} loadPage 按页加载数据的函数
   * @returns {Promise<Array<object>>} 合并后的记录
   */
  async function allPages(loadPage) {
    const records = []
    let page = 1
    while (true) {
      const result = await loadPage({ page, pageSize: 100 })
      records.push(...result.records)
      if (BigInt(page) >= BigInt(result.totalPages)) {
        return records
      }
      page += 1
    }
  }

  /**
   * 按需加载非首屏公开数据，同一模块并发请求自动复用，并维护加载与错误态。
   * @param {string} key 模块名
   * @param {Function} loader 加载并写入模块数据的函数
   * @returns {Promise<void>} 对应模块的加载任务
   */
  function loadOptional(key, loader) {
    if (initialized.has(key)) {
      return Promise.resolve()
    }
    if (inflight.has(key)) {
      return inflight.get(key)
    }
    const state = optionalState[key]
    state.loading = true
    state.error = ''
    const task = loader()
      .then(() => {
        initialized.add(key)
      })
      .catch((error) => {
        state.error = error.message || '加载失败'
        throw error
      })
      .finally(() => {
        state.loading = false
        inflight.delete(key)
      })
    inflight.set(key, task)
    return task
  }

  /**
   * 按需加载分类列表（仅打开侧栏分类弹窗时请求）。
   * @returns {Promise<void>}
   */
  function ensureCategories() {
    return loadOptional('categories', async () => {
      const records = await allPages((params) => getDirectoryPage('categories', params))
      categories.value = records.map((item) => ({
        ...item, id: item.categoryId, name: item.categoryName,
      }))
    })
  }

  /**
   * 按需加载标签列表（仅打开侧栏标签弹窗时请求）。
   * @returns {Promise<void>}
   */
  function ensureTags() {
    return loadOptional('tags', async () => {
      const records = await allPages((params) => getDirectoryPage('tags', params))
      tags.value = records.map((item) => ({
        ...item, id: item.tagId, name: item.tagName,
      }))
    })
  }

  /**
   * 按需加载社交外链（仅进入关于页时请求）。
   * @returns {Promise<void>}
   */
  function ensureSocialLinks() {
    return loadOptional('social', async () => {
      socialLinks.value = (await getSocialLinks()).data
    })
  }

  /**
   * 加载博客首屏必需数据（资料、统计、配置、音乐），重试失败模块并复用已加载数据。
   * @returns {Promise<void>} 所有首屏数据请求结束后完成
   */
  function init() {
    // 1. 多个页面同时初始化时共用同一批请求。
    if (pending) {
      return pending
    }
    // 2. 分别整理资料、统计、配置和音乐，保留字符串计数。
    const sources = [
      ['profile', async () => {
        const { data } = await getSiteProfile()
        personalInfo.value = {
          ...data,
          nickname: data?.nickname || '', tag: data?.tagline || '',
          github: data?.githubUrl, email: data?.publicEmail,
        }
      }],
      ['report', async () => {
        const { data } = await getSiteStatistics()
        report.value = {
          articleTotalCount: data.articleCount, categoryTotalCount: data.categoryCount,
          tagTotalCount: data.tagCount, viewTodayCount: data.todayPageViewCount,
          viewTotalCount: data.pageViewCount, visitorTotalCount: data.visitorCount,
        }
      }],
      ['site', async () => {
        const { data } = await getSiteConfigs()
        site.value = data.find((item) => item.configKey === 'site')?.configValue || {}
      }],
      ['music', async () => {
        // 首批歌曲拿到即可播放，后续失败时从未完成的页继续。
        while (true) {
          const { records, totalPages } = await getMusicPage({ page: musicPage, pageSize: 100 })
          const tracks = records.map((item) => ({
            ...item,
            id: item.musicId,
            album: typeof item.album === 'string' ? item.album.trim() : '',
            musicUrl: item.audioUrl,
            coverImage: item.coverUrl,
          }))
          musics.value.push(...tracks)
          if (BigInt(musicPage) >= BigInt(totalPages)) {
            return
          }
          musicPage += 1
        }
      }],
    ]
    // 3. 只补齐未成功的模块，全部结束后再更新首屏状态。
    pending = Promise.allSettled(sources.map(async ([key, load]) => {
      if (!initialized.has(key)) {
        await load()
        initialized.add(key)
      }
    })).then((results) => {
      const failure = results.find((result) => result.status === 'rejected')
      loadError.value = failure ? failure.reason.message : ''
      loaded.value = !failure
    }).finally(() => {
      pending = null
    })
    return pending
  }

  return {
    personalInfo, report, site, categories, tags, musics, socialLinks,
    loaded, loadError, optionalState, init, ensureCategories, ensureTags, ensureSocialLinks,
  }
})

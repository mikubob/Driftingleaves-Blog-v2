<script setup>
/**
 * 简历首页
 * 分区加载个人资料、技能与经历，管理在线连接、列表展开和打印。
 */
import { createOnlineConnection } from '@/utils/online.js'
import { apiRoot } from '@/utils/request.js'
import { getProfile, getSocialLinks } from '@/api/personalInfo.js'
import { getExperiences } from '@/api/experience.js'
import { getSkills } from '@/api/skill.js'
import { getOnlineTicket, recordPageView } from '@/api/analytics.js'
import { getFingerprint } from '@/utils/tracking.js'
import RequestFailure from '@/components/RequestFailure.vue'
import { setRequestFailureHandler } from '@/utils/request.js'
import { computed, onBeforeMount, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { useThemeStore } from '@/stores/index.js'
import { vReveal } from '@/directives/reveal.js'

/** 取票与浏览记录复用同一访客标识，每次上报读取当前路径。 */
function currentVisit() {
  return { fingerprint: getFingerprint(), pagePath: window.location.pathname }
}

const connection = createOnlineConnection({
  apiRoot,
  requestTicket: getOnlineTicket,
  payload: currentVisit
})
onMounted(connection.start)
onBeforeUnmount(connection.stop)

const resources = reactive({
  profile: { data: null, loading: false, error: '' },
  socials: { data: [], loading: false, error: '' },
  experiences: { data: [], loading: false, error: '' },
  skills: { data: [], loading: false, error: '' }
})
const loaders = {
  profile: getProfile,
  socials: getSocialLinks,
  experiences: getExperiences,
  skills: getSkills
}
const controller = new AbortController()
const themeStore = useThemeStore()
const { theme } = storeToRefs(themeStore)
const themeButton = ref(null)
const failedAvatar = ref('')
const failedSocialIcons = reactive(new Set())
const failedSkillIcons = reactive(new Set())
const batchSizes = { education: 5, work: 5, projects: 3, skills: 5 }
const visibleCounts = ref({ ...batchSizes })
const hasExpandedSections = computed(() =>
  Object.keys(batchSizes).some((id) => visibleCounts.value[id] > batchSizes[id])
)
/**
 * 判断图标是否应按远程图片显示。
 * @param {string|null} icon 图标键或地址
 * @returns {boolean} 是否使用图片
 */
const isImageIcon = (icon) => /^https?:/i.test(icon || '')
/**
 * 识别邮件链接。
 * @param {string} url 联系地址
 * @returns {boolean} 是否为邮件链接
 */
const isMailto = (url) => /^mailto:/i.test(url || '')

/**
 * 生成社交链接去重键，保留原链接供点击。
 * @param {string} url 联系地址
 * @returns {string} 去重键
 */
function normalizeLinkKey(url) {
  // 请求入口已校验协议和邮件编码，页面只处理显示时的去重。
  if (isMailto(url)) {
    return 'mailto:' + decodeURIComponent(url.slice(7)).toLowerCase()
  }
  const parsed = new URL(url)
  return parsed.origin + parsed.pathname.replace(/\/$/, '') + parsed.search + parsed.hash
}

/** 头部联系栏：固定展示 QQ 与个人资料中的邮箱、GitHub、网站，与关于页联系我保持一致。 */
const contactLinks = computed(() => {
  // 1. 资料可用后才显示联系栏，固定入口排在最前。
  const profile = resources.profile.data
  if (!profile) {
    return []
  }
  const links = [
    {
      key: 'qq',
      name: 'QQ 2386782347',
      icon: 'chat',
      url: ''
    }
  ]
  // 2. 按邮箱、GitHub、网站的顺序补充公开信息。
  if (profile.publicEmail) {
    links.push({
      key: 'email',
      name: profile.publicEmail,
      icon: 'mail',
      url: `mailto:${encodeURIComponent(profile.publicEmail)}`
    })
  }
  if (profile.githubUrl) {
    links.push({
      key: 'github',
      name:
        profile.githubUrl.replace(/^https?:\/\/(www\.)?github\.com\//i, '').replace(/\/$/, '') ||
        'GitHub',
      icon: 'github',
      url: profile.githubUrl
    })
  }
  if (profile.website) {
    links.push({
      key: 'website',
      name: profile.website.replace(/^https?:\/\//i, '').replace(/\/$/, ''),
      icon: 'globe',
      url: profile.website
    })
  }
  return links
})

/** 社交链接胶囊：保留后台配置的 GitHub、博客等入口，仅过滤简历页自身、重复邮箱及列表内重复地址。 */
const socialLinks = computed(() => {
  // 1. 提前登记联系栏邮箱，其他类型的入口仍可在社交区显示。
  const publicEmail = resources.profile.data?.publicEmail
  const seen = new Set(publicEmail ? [`mailto:${publicEmail.toLowerCase()}`] : [])
  // 2. 跳过简历自身及重复地址，保留每个地址第一次出现的位置。
  return resources.socials.data.filter((link) => {
    if (link.name === '简历') {
      return false
    }
    const key = normalizeLinkKey(link.url)
    if (seen.has(key)) {
      return false
    }
    seen.add(key)
    return true
  })
})

/** 按经历类型生成章节和导航，共用同一份非空分组。 */
const experienceGroups = computed(() => {
  // 1. 固定章节顺序，类型编号对应接口的 experienceType。
  const groups = [
    { id: 'education', title: '教育经历', icon: 'education', type: 0 },
    { id: 'work', title: '实习 & 工作经历', icon: 'work', type: 1 },
    { id: 'projects', title: '项目经历', icon: 'project', type: 2 }
  ]

  // 2. 保留各组内的接口顺序，空章节不生成导航入口。
  const sections = []
  for (const { type, ...group } of groups) {
    const items = resources.experiences.data.filter((item) => item.experienceType === type)
    if (items.length > 0) {
      sections.push({ ...group, items })
    }
  }
  return sections
})

// 1. 有简历正文且所有区块加载成功后才允许打印。
const hasContent = computed(
  () =>
    resources.profile.data !== null ||
    resources.experiences.data.length > 0 ||
    resources.skills.data.length > 0
)
const canPrint = computed(
  () =>
    hasContent.value &&
    Object.values(resources).every((resource) => !resource.loading && !resource.error)
)

/**
 * 打开完整简历的打印对话框。
 * @returns {void}
 */
function printResume() {
  // 2. 折叠规则只对屏幕生效，打印时无需修改可见条数。
  window.print()
}

/**
 * 独立加载或重试一个区块，不清空其他区块。
 * @param {keyof typeof loaders} name 区块名称
 * @returns {Promise<void>} 区块加载结束
 */
async function loadResource(name) {
  const resource = resources[name]
  // 1. 首次渲染前与手动重试共用入口，连续触发时只允许一个在途请求。
  if (resource.loading || controller.signal.aborted) {
    return
  }
  resource.loading = true
  resource.error = ''

  try {
    // 2. 资料返回时保留异常页已经设置的标题。
    const data = await loaders[name](controller.signal)
    if (controller.signal.aborted) {
      return
    }
    resource.data = data
    if (name === 'profile' && resource.data) {
      document.title = `${resource.data.nickname} · 在线简历`
    }
  } catch (error) {
    // 3. 忽略卸载引起的取消，其他错误保留给区块重试。
    if (!controller.signal.aborted) {
      resource.error = error.message
    }
  } finally {
    if (!controller.signal.aborted) {
      resource.loading = false
    }
  }
}

/**
 * 收起所有已展开的章节。
 * @returns {void}
 */
function collapseAll() {
  // 1. 各章节恢复各自的首批条数。
  visibleCounts.value = { ...batchSizes }
  // 2. 全部收起按钮将消失，把焦点移回工具栏且不滚动页面。
  themeButton.value.focus({ preventScroll: true })
}

onBeforeMount(async () => {
  // 1. 同步主题并并行加载各区块，等待资料更新页面标题。
  themeStore.startSync()
  await Promise.all(Object.keys(loaders).map(loadResource))
  if (controller.signal.aborted) {
    return
  }

  // 2. 首次加载结束后只上报一次，手动重试区块不会重复计数。
  try {
    await recordPageView(
      { ...currentVisit(), pageTitle: document.title, referer: document.referrer },
      controller.signal
    )
  } catch (error) {
    if (error.name !== 'AbortError') {
      console.warn('简历浏览统计未完成', error.status ?? error.name)
    }
  }
})

onBeforeUnmount(() => {
  controller.abort()
  themeStore.stopSync()
})
const requestFailure = ref(null)
setRequestFailureHandler((error) => {
  requestFailure.value ??= error
  // 进入全屏错误页后不再更新区块或上报本次浏览。
  controller.abort()
  connection.stop()
})
onBeforeUnmount(() => setRequestFailureHandler())
</script>

<template>
  <RequestFailure v-if="requestFailure" :error="requestFailure" />
  <div v-else>
    <a class="skip-link no-print" href="#resume">跳至简历内容</a>

    <main id="resume" class="cv-page" tabindex="-1">
      <div class="resume-bar no-print">
        <nav
          v-if="experienceGroups.length || resources.skills.data.length"
          class="section-nav"
          aria-label="简历章节"
        >
          <a v-for="group in experienceGroups" :key="group.id" :href="`#${group.id}`">{{
            group.title
          }}</a>
          <a v-if="resources.skills.data.length" href="#skills">专业技能</a>
        </nav>
        <div class="toolbar" role="group" aria-label="简历工具">
          <button
            v-if="hasExpandedSections"
            type="button"
            class="bar-button collapse-all"
            @click="collapseAll"
          >
            <CvIcon name="collapse" />全部收起
          </button>
          <button
            ref="themeButton"
            type="button"
            class="bar-button icon-button"
            :aria-label="theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
            :title="theme === 'dark' ? '切换浅色主题' : '切换深色主题'"
            @click="themeStore.toggleTheme"
          >
            <CvIcon :name="theme === 'dark' ? 'sun' : 'moon'" />
          </button>
          <button
            type="button"
            class="bar-button icon-button"
            aria-label="打印 / 导出 PDF"
            title="打印 / 导出 PDF"
            :disabled="!canPrint"
            @click="printResume"
          >
            <CvIcon name="print" />
          </button>
        </div>
      </div>

      <header class="hero">
        <template v-if="resources.profile.data">
          <img
            v-if="resources.profile.data.avatar && failedAvatar !== resources.profile.data.avatar"
            :src="resources.profile.data.avatar"
            alt="个人头像"
            class="avatar"
            referrerpolicy="strict-origin-when-cross-origin"
            @error="failedAvatar = resources.profile.data.avatar"
          />
          <h1>{{ resources.profile.data.nickname }}</h1>
          <p v-if="resources.profile.data.tagline" class="tagline">
            {{ resources.profile.data.tagline }}
          </p>
        </template>
        <!-- 个人资料加载中显示骨架屏，避免内容突然出现。 -->
        <div
          v-else-if="resources.profile.loading"
          class="hero-skeleton no-print"
          aria-hidden="true"
        >
          <span class="skeleton skeleton-avatar"></span>
          <span class="skeleton skeleton-title"></span>
          <span class="skeleton skeleton-text"></span>
        </div>
        <template v-else>
          <h1>在线简历</h1>
          <p v-if="!resources.profile.error" class="muted">个人资料尚未公开</p>
        </template>
        <ResourceStatus
          label="个人资料"
          :resource="resources.profile"
          @retry="loadResource('profile')"
        />
        <ul v-if="contactLinks.length" class="contact-list" aria-label="公开联系方式">
          <li v-for="link in contactLinks" :key="link.key">
            <a
              v-if="link.url"
              :href="link.url"
              :target="isMailto(link.url) ? undefined : '_blank'"
              :rel="isMailto(link.url) ? undefined : 'noopener noreferrer'"
            >
              <CvIcon :name="link.icon" />{{ link.name }}
            </a>
            <template v-else> <CvIcon :name="link.icon" />{{ link.name }} </template>
          </li>
        </ul>
        <ResourceStatus
          label="社交链接"
          :resource="resources.socials"
          @retry="loadResource('socials')"
        />
        <ul v-if="socialLinks.length" class="contact-list social-pill-list" aria-label="社交链接">
          <li v-for="link in socialLinks" :key="link.socialId">
            <a
              :href="link.url"
              :target="isMailto(link.url) ? undefined : '_blank'"
              :rel="isMailto(link.url) ? undefined : 'noopener noreferrer'"
            >
              <img
                v-if="isImageIcon(link.icon) && !failedSocialIcons.has(link.icon)"
                :src="link.icon"
                alt=""
                referrerpolicy="strict-origin-when-cross-origin"
                @error="failedSocialIcons.add(link.icon)"
              />
              <CvIcon v-else :name="isImageIcon(link.icon) ? 'link' : link.icon || 'link'" />{{
                link.name
              }}
            </a>
          </li>
        </ul>
      </header>

      <ResourceStatus
        label="简历经历"
        :resource="resources.experiences"
        @retry="loadResource('experiences')"
      />

      <div
        v-if="resources.experiences.loading"
        class="resume-section skeleton-group no-print"
        aria-hidden="true"
      >
        <span class="skeleton skeleton-heading"></span>
        <ol class="timeline">
          <li v-for="index in 2" :key="index" class="timeline-item">
            <div class="experience-card skeleton-card">
              <span class="skeleton skeleton-logo"></span>
              <div class="skeleton-lines">
                <span class="skeleton skeleton-line"></span>
                <span class="skeleton skeleton-line short"></span>
              </div>
            </div>
          </li>
        </ol>
      </div>

      <ExperienceSection
        v-for="group in experienceGroups"
        :id="group.id"
        :key="group.id"
        v-model:visible-count="visibleCounts[group.id]"
        :title="group.title"
        :icon="group.icon"
        :items="group.items"
        :batch-size="batchSizes[group.id]"
      />
      <p
        v-if="
          !resources.experiences.loading &&
          !resources.experiences.error &&
          !resources.experiences.data.length
        "
        v-reveal
        class="empty-message"
      >
        暂无公开的教育、工作或项目经历。
      </p>

      <section id="skills" class="resume-section" aria-labelledby="skills-title">
        <h2 id="skills-title" v-reveal class="section-title"><CvIcon name="code" />专业技能</h2>
        <ResourceStatus
          label="专业技能"
          :resource="resources.skills"
          @retry="loadResource('skills')"
        />
        <ul v-if="resources.skills.data.length" id="skills-list" class="skill-list">
          <li
            v-for="(skill, index) in resources.skills.data"
            :key="skill.skillId"
            v-reveal
            class="skill-row"
            :class="{ 'batch-hidden': index >= visibleCounts.skills }"
            :style="{ '--reveal-index': index % batchSizes.skills }"
            :tabindex="index >= batchSizes.skills ? -1 : undefined"
          >
            <img
              v-if="isImageIcon(skill.icon) && !failedSkillIcons.has(skill.icon)"
              :src="skill.icon"
              alt=""
              class="skill-logo"
              loading="lazy"
              referrerpolicy="strict-origin-when-cross-origin"
              @error="failedSkillIcons.add(skill.icon)"
            />
            <div
              v-else-if="skill.icon && !isImageIcon(skill.icon)"
              class="skill-logo skill-initial"
            >
              <CvIcon :name="skill.icon" />
            </div>
            <div v-else class="skill-logo skill-initial" aria-hidden="true">
              {{ Array.from(skill.name)[0] }}
            </div>
            <div class="skill-info">
              <h3>{{ skill.name }}</h3>
              <p v-if="skill.description">{{ skill.description }}</p>
            </div>
          </li>
        </ul>
        <ul
          v-else-if="resources.skills.loading"
          class="skill-list skeleton-group no-print"
          aria-hidden="true"
        >
          <li v-for="index in 3" :key="index" class="skill-row skeleton-card">
            <span class="skeleton skeleton-logo"></span>
            <div class="skeleton-lines">
              <span class="skeleton skeleton-line"></span>
              <span class="skeleton skeleton-line short"></span>
            </div>
          </li>
        </ul>
        <p v-else-if="!resources.skills.error" v-reveal class="empty-message">暂无公开的技能。</p>
        <BatchControls
          v-model="visibleCounts.skills"
          list-id="skills-list"
          title="专业技能"
          :total="resources.skills.data.length"
          :batch-size="batchSizes.skills"
        />
      </section>

      <footer v-reveal class="page-footer">
        <span class="brand-mark-wrap">
          <span class="brand-mark" aria-hidden="true">
            <svg viewBox="0 0 48 48" width="20" height="20">
              <rect width="48" height="48" rx="12" fill="currentColor" />
              <path
                d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8"
                fill="none"
                stroke="var(--brand-mark-stroke, #fafafa)"
                stroke-width="2.5"
                stroke-linecap="round"
                stroke-linejoin="round"
              />
            </svg>
          </span>
          <span class="sr-only">Drifting Leaves</span>
        </span>
        <span>在线简历</span>
      </footer>
    </main>
  </div>
</template>

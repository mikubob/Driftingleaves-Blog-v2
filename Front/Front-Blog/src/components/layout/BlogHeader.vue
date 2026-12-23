<script setup>
/**
 * 博客导航栏
 * 根据可用宽度切换导航布局，管理账号菜单、音乐播放和歌词同步。
 */
import { ref, computed, nextTick, onMounted, onBeforeUnmount, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { logout, session } from '@/stores/session.js'
import { useBlogStore, useThemeStore } from '@/stores'
import { findLyricText, loadLyrics } from '@/utils/lyrics.js'

const props = defineProps({
  /** 顶栏下方有封面时使用覆图配色。 */
  overImage: Boolean,
})
const router = useRouter()
const route = useRoute()
const blogStore = useBlogStore()
const themeStore = useThemeStore()

const isDark = computed(() => themeStore.isDark)

/* 滚动检测 */
const scrolled = ref(false)
const handleScroll = () => {
  scrolled.value = window.scrollY > 60
}
onMounted(() => {
  handleScroll()
  window.addEventListener('scroll', handleScroll, { passive: true })
})

/* 导航布局 */
const mobileNavVisible = ref(false)
const compactNav = ref(false)
const openPopover = ref('')
const signingOut = ref(false)
const failedAvatarUrl = ref('')
const headerInnerRef = ref(null)
const headerRightRef = ref(null)
const siteTitleRef = ref(null)
const navDesktopRef = ref(null)
const accountControlRef = ref(null)
const miniPlayerWrapRef = ref(null)
const themeSwitchRef = ref(null)

/* 音乐播放 */
const audioPreload = ref('none')
const playbackState = ref('paused')
const isPlaying = computed(() => playbackState.value === 'playing')
const isBuffering = computed(() => playbackState.value === 'buffering')
const playLabel = computed(() => {
  if (isBuffering.value) {
    return '缓冲中，点击暂停'
  }
  return isPlaying.value ? '暂停' : '播放'
})
const audioRef = ref(null)
const musicIndex = ref(0)
const musicListVisible = ref(false)
const failedCovers = ref(new Set())
const lyrics = ref([])
const lyricLoading = ref(false)
const lyricError = ref('')
const playbackTime = ref(0)
let lyricController
let playVersion = 0

const currentTrack = computed(() => blogStore.musics[musicIndex.value] || null)
const currentLyric = computed(() => {
  if (!musicListVisible.value) {
    return '♪'
  }
  return findLyricText(lyrics.value, playbackTime.value) || '♪'
})

function trackDetails(track) {
  return [track.artist, track.album?.trim()].filter(Boolean).join(' · ')
}

function onAudioTimeUpdate(event) {
  if (musicListVisible.value) {
    playbackTime.value = event.target.currentTime
  }
}

/**
 * 切歌或收起面板时取消旧歌词请求。
 * @returns {Promise<void>}
 */
async function loadCurrentLyrics() {
  // 1. 切歌或收起面板时清除上一首的加载状态。
  lyricController?.abort()
  lyrics.value = []
  lyricError.value = ''
  lyricLoading.value = false
  const track = currentTrack.value
  if (!musicListVisible.value || !track?.lyricUrl) {
    return
  }
  // 2. 仅当前请求可以更新歌词、错误和加载状态。
  const controller = new AbortController()
  lyricController = controller
  lyricLoading.value = true
  try {
    const lines = await loadLyrics(track.lyricUrl, track.lyricType, controller.signal)
    if (!controller.signal.aborted) {
      lyrics.value = lines
    }
  } catch (failure) {
    if (!controller.signal.aborted) {
      lyricError.value = failure.message
    }
  } finally {
    if (!controller.signal.aborted) {
      lyricLoading.value = false
    }
  }
}

watch([() => currentTrack.value?.musicId, musicListVisible], ([, visible], [, prevVisible]) => {
  // 仅在展开面板时同步当前播放进度，避免切歌时读到上一首歌尚未重置的 currentTime。
  if (visible && !prevVisible && audioRef.value) {
    playbackTime.value = audioRef.value.currentTime
  }
  loadCurrentLyrics()
})

let headerResizeObserver = null
let headerLayoutFrame = 0

/**
 * 根据导航居中所需的实际宽度决定是否折叠。
 * @returns {void}
 */
const syncHeaderLayout = () => {
  const headerInnerEl = headerInnerRef.value
  const siteTitleEl = siteTitleRef.value?.$el ?? siteTitleRef.value
  const navDesktopEl = navDesktopRef.value
  const headerRightEl = headerRightRef.value
  if (!headerInnerEl || !siteTitleEl || !navDesktopEl || !headerRightEl) {
    return
  }

  // 1. 测量标题、导航和右侧工具的实际宽度。
  const titleWidth = siteTitleEl.getBoundingClientRect().width
  const navWidth = navDesktopEl.getBoundingClientRect().width
  // 窄屏时桌面工具仍保留测量宽度，放宽窗口后可以恢复桌面导航。
  const rightItems = [miniPlayerWrapRef.value, themeSwitchRef.value, accountControlRef.value].filter(Boolean)
  const rightGap = parseFloat(getComputedStyle(headerRightEl).gap)
  const rightWidth = rightItems.reduce((sum, item) => sum + item.getBoundingClientRect().width, 0)
    + (rightItems.length - 1) * rightGap
  const headerStyle = getComputedStyle(headerInnerEl)
  const padding = 2 * parseFloat(headerStyle.getPropertyValue('--desktop-header-padding'))
  // 2. 两侧都为较宽的一侧留足空间，保证导航居中。
  const requiredWidth = navWidth + 2 * Math.max(titleWidth, rightWidth) + 2 * parseFloat(headerStyle.columnGap) + padding

  compactNav.value = requiredWidth > headerInnerEl.clientWidth
}

/** 合并同帧多次尺寸变化通知，避免重复触发布局重算。 */
const scheduleHeaderLayout = () => {
  if (headerLayoutFrame || !headerInnerRef.value) {
    return
  }
  headerLayoutFrame = requestAnimationFrame(() => {
    headerLayoutFrame = 0
    syncHeaderLayout()
  })
}

/**
 * 切换当前歌曲的播放状态。
 * @returns {Promise<void>}
 */
const togglePlay = async () => {
  const audio = audioRef.value
  if (!audio || !currentTrack.value) {
    return
  }
  if (!audio.paused && !audio.error) {
    playVersion += 1
    audio.pause()
    return
  }
  await playAudio(audio)
}

/** 播放当前音频，媒体加载错误由 error 事件统一提示。 */
async function playAudio(audio) {
  if (audio !== audioRef.value) {
    return
  }
  const version = ++playVersion
  if (audio.error) {
    audio.load()
  }
  playbackState.value = 'buffering'
  try {
    await audio.play()
    if (version === playVersion && !audio.paused) {
      playbackState.value = 'playing'
    }
  } catch (failure) {
    if (version !== playVersion || failure.name === 'AbortError' || audio.error || audio !== audioRef.value) {
      return
    }
    playbackState.value = 'paused'
    ElMessage.error(failure.name === 'NotSupportedError' ? '浏览器不支持此音频格式' : '播放失败，请手动重试')
  }
}

/** 预取元数据时不显示缓冲，已有足够数据时忽略下载停顿。 */
function syncPlaybackState({ target }) {
  if (target.paused || target.error) {
    playbackState.value = 'paused'
  } else if (target.readyState < target.HAVE_FUTURE_DATA) {
    playbackState.value = 'buffering'
  } else {
    playbackState.value = 'playing'
  }
}

/** 区分解码失败和资源加载失败。 */
function onAudioError(event) {
  playbackState.value = 'paused'
  const code = event.target.error?.code
  if (code === MediaError.MEDIA_ERR_DECODE) {
    ElMessage.error('浏览器无法解码此音频，请切换曲目')
  } else if (code === MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED) {
    ElMessage.error('音频不可访问或浏览器不支持此格式')
  } else if (code === MediaError.MEDIA_ERR_NETWORK) {
    ElMessage.error('音频加载失败，请检查网络后重试')
  }
}

/**
 * 切换到指定曲目。
 * @param {number} index 曲目下标
 * @returns {void}
 */
const playTrack = (index) => {
  const audio = audioRef.value
  if (!audio) {
    return
  }
  playbackTime.value = 0
  if (index === musicIndex.value) {
    audio.currentTime = 0
    playAudio(audio)
    return
  }

  // Vue 更新 src 后浏览器会自动加载新曲目。
  musicIndex.value = index
  const version = ++playVersion
  nextTick(() => {
    if (version === playVersion) {
      void playAudio(audio)
    }
  })
}

const nextTrack = () => {
  playbackState.value = 'paused'
  if (!blogStore.musics.length) {
    return
  }
  playTrack((musicIndex.value + 1) % blogStore.musics.length)
}

const toggleMusicList = () => {
  audioPreload.value = 'metadata'
  openPopover.value = ''
  musicListVisible.value = !musicListVisible.value
}

const readingLinks = [
  { label: '博客', to: '/', icon: 'icon-boke' },
  { label: '归档', to: '/archive', icon: 'icon-guidang' },
  { label: '热门', to: '/hot', icon: 'fire' },
  { label: '关于', to: '/about', icon: 'icon-guanyu' },
]
const exploreLinks = computed(() => [
  { label: '主页', href: blogStore.personalInfo.website, icon: 'icon-zhuye' },
  { label: '友链', to: '/links', icon: 'icon-lianjie' },
  { label: '留言', to: '/message', icon: 'icon-liuyan' },
  { label: '开往', href: 'https://www.travellings.cn/go.html', icon: 'icon-subway' },
].filter((item) => item.to || item.href))
const drawerGroups = computed(() => [
  { label: '阅读', links: readingLinks },
  { label: '探索', links: exploreLinks.value },
])

let exploreCloseTimer

function cancelExploreClose() {
  clearTimeout(exploreCloseTimer)
  exploreCloseTimer = undefined
}

function openExploreOnHover(event) {
  if (event.pointerType !== 'mouse' || compactNav.value) {
    return
  }
  cancelExploreClose()
  musicListVisible.value = false
  openPopover.value = 'explore'
}

function delayExploreClose(event) {
  if (event.pointerType !== 'mouse' || openPopover.value !== 'explore') {
    return
  }
  const container = event.currentTarget
  cancelExploreClose()
  exploreCloseTimer = setTimeout(() => {
    // 键盘仍在菜单内操作时，等焦点移出再关闭。
    if (!container.querySelector(':focus-visible')) {
      openPopover.value = ''
    }
  }, 200)
}

// 点击、路由切换和紧凑布局都会改变当前面板。
watch(openPopover, cancelExploreClose)

function closeHoveredExplore(event) {
  if (event.key === 'Escape' && openPopover.value === 'explore') {
    openPopover.value = ''
  }
}

function togglePopover(name) {
  musicListVisible.value = false
  openPopover.value = openPopover.value === name ? '' : name
}

function closePopoverOnFocusOut(event) {
  if (openPopover.value === event.currentTarget.dataset.headerPopover
    && !event.currentTarget.contains(event.relatedTarget)) {
    openPopover.value = ''
  }
}

function closePopoverOnEscape(event) {
  if (openPopover.value) {
    openPopover.value = ''
    event.currentTarget.querySelector('button').focus()
  }
}

function closeMusicOnEscape() {
  if (musicListVisible.value) {
    musicListVisible.value = false
    miniPlayerWrapRef.value.querySelector('.mini-player').focus()
  }
}

function closePopoverOnOutsideClick(event) {
  if (musicListVisible.value && !miniPlayerWrapRef.value?.contains(event.target)) {
    musicListVisible.value = false
  }
  if (openPopover.value && !event.target.closest('[data-header-popover]')) {
    openPopover.value = ''
  }
}

/**
 * 退出当前账号。
 * @returns {Promise<void>}
 */
async function signOut() {
  if (signingOut.value) {
    return
  }
  signingOut.value = true
  try {
    await logout()
    await router.push('/')
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    signingOut.value = false
  }
}

watch(() => route.fullPath, () => {
  musicListVisible.value = false
  openPopover.value = ''
  mobileNavVisible.value = false
})

watch(() => session.user, (user) => {
  if (!user && openPopover.value === 'account') {
    openPopover.value = ''
  }
})

watch(compactNav, (compact) => {
  if (compact) {
    musicListVisible.value = false
    if (openPopover.value === 'explore') {
      openPopover.value = ''
    }
  } else {
    mobileNavVisible.value = false
  }
})

watch(currentTrack, scheduleHeaderLayout, { flush: 'post' })

onMounted(() => {
  document.addEventListener('keydown', closeHoveredExplore)
  document.addEventListener('pointerdown', closePopoverOnOutsideClick)
  scheduleHeaderLayout()

  if (typeof ResizeObserver !== 'undefined') {
    headerResizeObserver = new ResizeObserver(scheduleHeaderLayout)
    for (const target of [headerInnerRef.value, headerRightRef.value, navDesktopRef.value, siteTitleRef.value?.$el]) {
      if (target) {
        headerResizeObserver.observe(target)
      }
    }
  } else {
    window.addEventListener('resize', scheduleHeaderLayout, { passive: true })
  }
})

onBeforeUnmount(() => {
  // 在模板引用清空前停止播放、释放媒体连接，并使切歌和播放回调失效。
  playVersion += 1
  lyricController?.abort()
  const audio = audioRef.value
  if (audio) {
    audio.pause()
    audio.removeAttribute('src')
    audio.load()
  }
  window.removeEventListener('scroll', handleScroll)
  window.removeEventListener('resize', scheduleHeaderLayout)
  cancelExploreClose()
  document.removeEventListener('keydown', closeHoveredExplore)
  document.removeEventListener('pointerdown', closePopoverOnOutsideClick)
  if (headerLayoutFrame) {
    cancelAnimationFrame(headerLayoutFrame)
    headerLayoutFrame = 0
  }
  headerResizeObserver?.disconnect()
  headerResizeObserver = null
})
</script>

<template>
  <header
    class="site-header"
    :class="{ solid: scrolled || !props.overImage, compact: compactNav }"
  >
    <svg class="nav-icon-definitions" width="0" height="0" aria-hidden="true">
      <symbol id="blog-nav-fire" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
        stroke-linecap="round" stroke-linejoin="round">
        <path d="M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z" />
      </symbol>
      <symbol id="blog-nav-compass" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
        stroke-linecap="round" stroke-linejoin="round">
        <circle cx="12" cy="12" r="9.5" />
        <path d="m16.5 7.5-2.8 6.2-6.2 2.8 2.8-6.2z" />
      </symbol>
    </svg>
    <div ref="headerInnerRef" class="header-inner">
      <router-link ref="siteTitleRef" to="/" class="site-title">
        <span class="brand-mark" aria-hidden="true">
          <svg viewBox="0 0 48 48" width="28" height="28">
            <rect width="48" height="48" rx="12" fill="#242424" />
            <path d="M13 30C10 16 24 11 36 12c1 12-4 26-18 23m-4 1 16-18m-8 9v-8m0 8h8" fill="none" stroke="#fafafa" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </span>
        <span class="site-name">{{ blogStore.site.title || 'DriftingLeaves Blog' }}</span>
      </router-link>
      <nav ref="navDesktopRef" class="nav-desktop" aria-label="博客导航" :inert="compactNav">
        <router-link v-for="item in readingLinks" :key="item.to" :to="item.to" class="nav-link">
          <svg v-if="item.icon === 'fire'" class="nav-item-icon" aria-hidden="true">
            <use href="#blog-nav-fire" />
          </svg>
          <i v-else :class="['nav-item-icon', 'iconfont', item.icon]" aria-hidden="true" />
          {{ item.label }}
        </router-link>
        <div
          class="header-popover"
          data-header-popover="explore"
          @pointerenter="openExploreOnHover"
          @pointerleave="delayExploreClose"
          @focusin="cancelExploreClose"
          @focusout="closePopoverOnFocusOut"
          @keydown.esc="closePopoverOnEscape"
        >
          <button
            type="button"
            class="nav-link"
            aria-controls="blog-explore-menu"
            :aria-expanded="openPopover === 'explore'"
            @click="togglePopover('explore')"
          >
            <svg class="nav-item-icon" aria-hidden="true">
              <use href="#blog-nav-compass" />
            </svg>
            探索 <span class="nav-chevron" aria-hidden="true" />
          </button>
          <Transition name="explore">
            <div
              v-show="openPopover === 'explore'"
              id="blog-explore-menu"
              class="header-popover-panel"
              :inert="openPopover !== 'explore'"
            >
              <component
                :is="item.href ? 'a' : RouterLink"
                v-for="item in exploreLinks"
                :key="item.label"
                v-bind="item.href ? { href: item.href, target: '_blank', rel: 'noopener noreferrer' } : { to: item.to }"
                class="header-popover-item"
                @click="openPopover = ''"
              >
                <i :class="['nav-item-icon', 'iconfont', item.icon]" aria-hidden="true" />
                {{ item.label }} <span v-if="item.href" aria-label="在新标签页打开">↗</span>
              </component>
            </div>
          </Transition>
        </div>
      </nav>

      <div ref="headerRightRef" class="header-right">
        <div
          v-if="currentTrack"
          ref="miniPlayerWrapRef"
          class="mini-player-wrap"
          @keydown.esc.stop="closeMusicOnEscape"
        >
          <button
            type="button"
            class="mini-player"
            :class="{ 'is-playing': isPlaying }"
            :aria-label="isPlaying ? '播放器（播放中）' : '播放器'"
            aria-controls="blog-music-panel"
            :aria-expanded="musicListVisible"
            @mouseenter="audioPreload = 'metadata'"
            @focus="audioPreload = 'metadata'"
            @click="toggleMusicList"
          >
            <i aria-hidden="true" class="iconfont icon-yinle" :class="{ buffering: isBuffering }" />
          </button>
          <audio
            ref="audioRef"
            :src="currentTrack.audioUrl"
            :preload="audioPreload"
            @loadstart="syncPlaybackState"
            @waiting="syncPlaybackState"
            @stalled="syncPlaybackState"
            @canplay="syncPlaybackState"
            @playing="syncPlaybackState"
            @ended="nextTrack"
            @timeupdate="onAudioTimeUpdate"
            @pause="syncPlaybackState"
            @error="onAudioError"
          />
          <transition name="fade">
            <div
              v-show="musicListVisible"
              id="blog-music-panel"
              class="music-panel"
              :inert="!musicListVisible"
            >
              <div class="music-panel-header">
                <span><i aria-hidden="true" class="iconfont icon-yinle" /> 播放列表</span>
                <span class="music-panel-count">
                  {{ blogStore.musics.length }} 首
                </span>
              </div>
              <div class="music-panel-controls">
                <span class="music-panel-info">
                  <span class="music-panel-name">{{ currentTrack.title }}</span>
                  <span v-if="currentTrack.artist || currentTrack.album" class="music-panel-artist">
                    {{ trackDetails(currentTrack) }}
                  </span>
                </span>
                <button type="button" class="player-btn" :aria-label="playLabel" @click="togglePlay">
                  <i aria-hidden="true" class="iconfont" :class="isPlaying ? 'icon-zanting' : 'icon-play-full'" />
                  {{ isBuffering ? '缓冲中' : playLabel }}
                </button>
                <button type="button" class="player-btn" @click="nextTrack">
                  <i aria-hidden="true" class="iconfont icon-next" /> 下一首
                </button>
              </div>
              <div v-if="currentTrack.lyricUrl" class="player-lyrics" aria-label="当前曲目歌词">
                <p v-if="lyricLoading">正在加载歌词…</p>
                <p v-else-if="lyricError" role="alert">
                  {{ lyricError }}
                  <button type="button" @click="loadCurrentLyrics">重试</button>
                </p>
                <pre v-else-if="currentTrack.lyricType === 'txt'">{{ lyrics[0]?.text }}</pre>
                <p v-else>{{ currentLyric }}</p>
              </div>
              <ul class="music-panel-list">
                <li
                  v-for="(m, idx) in blogStore.musics"
                  :key="m.musicId"
                >
                  <button
                    type="button"
                    class="music-panel-item"
                    :class="{ active: idx === musicIndex }"
                    :aria-label="`播放 ${m.title} ${trackDetails(m)}`.trim()"
                    :aria-pressed="idx === musicIndex && isPlaying"
                    @click="playTrack(idx)"
                  >
                    <img
                      v-if="m.coverUrl && !failedCovers.has(m.coverUrl)"
                      :src="m.coverUrl"
                      alt=""
                      class="music-panel-cover"
                      @error="failedCovers.add(m.coverUrl)"
                    />
                    <i v-else class="music-panel-cover iconfont icon-yinle" aria-hidden="true" />
                    <span class="music-panel-info">
                      <span class="music-panel-name">{{ m.title }}</span>
                      <span v-if="m.artist || m.album" class="music-panel-artist">{{ trackDetails(m) }}</span>
                    </span>
                    <i
                      aria-hidden="true"
                      v-if="idx === musicIndex && isPlaying"
                      class="iconfont icon-yinle playing-icon"
                    />
                  </button>
                </li>
              </ul>
            </div>
          </transition>
        </div>
        <!-- 明暗模式切换 -->
        <label
          ref="themeSwitchRef"
          class="theme-switch"
          :title="isDark ? '切换到浅色模式' : '切换到暗色模式'"
          :inert="compactNav"
        >
          <input
            class="theme-switch__checkbox"
            type="checkbox"
            :checked="isDark"
            :aria-label="isDark ? '切换到浅色模式' : '切换到暗色模式'"
            @change="themeStore.toggle"
          />
          <div class="theme-switch__container">
            <div class="theme-switch__clouds"></div>
            <div class="theme-switch__stars-container">
              <svg
                xmlns="http://www.w3.org/2000/svg"
                viewBox="0 0 144 55"
                fill="none"
              >
                <path
                  fill-rule="evenodd"
                  clip-rule="evenodd"
                  d="M135.831 3.00688C135.055 3.85027 134.111 4.29946 133 4.35447C134.111 4.40947 135.055 4.85867 135.831 5.71123C136.607 6.55462 136.996 7.56303 136.996 8.72727C136.996 7.95722 137.172 7.25134 137.525 6.59129C137.886 5.93124 138.372 5.39954 138.98 5.00535C139.598 4.60199 140.268 4.39114 141 4.35447C139.88 4.2903 138.936 3.85027 138.16 3.00688C137.384 2.16348 136.996 1.16425 136.996 0C136.996 1.16425 136.607 2.16348 135.831 3.00688ZM31 23.3545C32.1114 23.2995 33.0551 22.8503 33.8313 22.0069C34.6075 21.1635 34.9956 20.1642 34.9956 19C34.9956 20.1642 35.3837 21.1635 36.1599 22.0069C36.9361 22.8503 37.8798 23.2903 39 23.3545C38.2679 23.3911 37.5976 23.602 36.9802 24.0053C36.3716 24.3995 35.8864 24.9312 35.5248 25.5913C35.172 26.2513 34.9956 26.9572 34.9956 27.7273C34.9956 26.563 34.6075 25.5546 33.8313 24.7112C33.0551 23.8587 32.1114 23.4095 31 23.3545ZM0 36.3545C1.11136 36.2995 2.05513 35.8503 2.83131 35.0069C3.6075 34.1635 3.99559 33.1642 3.99559 32C3.99559 33.1642 4.38368 34.1635 5.15987 35.0069C5.93605 35.8503 6.87982 36.2903 8 36.3545C7.26792 36.3911 6.59757 36.602 5.98015 37.0053C5.37155 37.3995 4.88644 37.9312 4.52481 38.5913C4.172 39.2513 3.99559 39.9572 3.99559 40.7273C3.99559 39.563 3.6075 38.5546 2.83131 37.7112C2.05513 36.8587 1.11136 36.4095 0 36.3545ZM56.8313 24.0069C56.0551 24.8503 55.1114 25.2995 54 25.3545C55.1114 25.4095 56.0551 25.8587 56.8313 26.7112C57.6075 27.5546 57.9956 28.563 57.9956 29.7273C57.9956 28.9572 58.172 28.2513 58.5248 27.5913C58.8864 26.9312 59.3716 26.3995 59.9802 26.0053C60.5976 25.602 61.2679 25.3911 62 25.3545C60.8798 25.2903 59.9361 24.8503 59.1599 24.0069C58.3837 23.1635 57.9956 22.1642 57.9956 21C57.9956 22.1642 57.6075 23.1635 56.8313 24.0069ZM81 25.3545C82.1114 25.2995 83.0551 24.8503 83.8313 24.0069C84.6075 23.1635 84.9956 22.1642 84.9956 21C84.9956 22.1642 85.3837 23.1635 86.1599 24.0069C86.9361 24.8503 87.8798 25.2903 89 25.3545C88.2679 25.3911 87.5976 25.602 86.9802 26.0053C86.3716 26.3995 85.8864 26.9312 85.5248 27.5913C85.172 28.2513 84.9956 28.9572 84.9956 29.7273C84.9956 28.563 84.6075 27.5546 83.8313 26.7112C83.0551 25.8587 82.1114 25.4095 81 25.3545ZM136 36.3545C137.111 36.2995 138.055 35.8503 138.831 35.0069C139.607 34.1635 139.996 33.1642 139.996 32C139.996 33.1642 140.384 34.1635 141.16 35.0069C141.936 35.8503 142.88 36.2903 144 36.3545C143.268 36.3911 142.598 36.602 141.98 37.0053C141.372 37.3995 140.886 37.9312 140.525 38.5913C140.172 39.2513 139.996 39.9572 139.996 40.7273C139.996 39.563 139.607 38.5546 138.831 37.7112C138.055 36.8587 137.111 36.4095 136 36.3545ZM101.831 49.0069C101.055 49.8503 100.111 50.2995 99 50.3545C100.111 50.4095 101.055 50.8587 101.831 51.7112C102.607 52.5546 102.996 53.563 102.996 54.7273C102.996 53.9572 103.172 53.2513 103.525 52.5913C103.886 51.9312 104.372 51.3995 104.98 51.0053C105.598 50.602 106.268 50.3911 107 50.3545C105.88 50.2903 104.936 49.8503 104.16 49.0069C103.384 48.1635 102.996 47.1642 102.996 46C102.996 47.1642 102.607 48.1635 101.831 49.0069Z"
                  fill="currentColor"
                />
              </svg>
            </div>
            <div class="theme-switch__circle-container">
              <div class="theme-switch__sun-moon-container">
                <div class="theme-switch__moon">
                  <div class="theme-switch__spot"></div>
                  <div class="theme-switch__spot"></div>
                  <div class="theme-switch__spot"></div>
                </div>
              </div>
            </div>
          </div>
        </label>

        <button
          type="button"
          class="mobile-menu-btn"
          :class="{ 'is-open': mobileNavVisible }"
          :aria-label="mobileNavVisible ? '关闭栏目菜单' : '打开栏目菜单'"
          aria-controls="blog-mobile-drawer"
          :aria-expanded="mobileNavVisible"
          @click="mobileNavVisible = !mobileNavVisible"
        >
          <span class="bar" aria-hidden="true" />
        </button>
        <div
          ref="accountControlRef"
          class="header-popover"
          data-header-popover="account"
          @focusout="closePopoverOnFocusOut"
          @keydown.esc="closePopoverOnEscape"
        >
          <template v-if="session.user">
            <button
              type="button"
              class="account-trigger"
              aria-label="打开账户菜单"
              aria-controls="blog-account-menu"
              :aria-expanded="openPopover === 'account'"
              @click="togglePopover('account')"
            >
              <img
                v-if="session.user.avatar && session.user.avatar !== failedAvatarUrl"
                :src="session.user.avatar"
                alt=""
                @error="failedAvatarUrl = session.user.avatar"
              />
              <i v-else class="iconfont icon-user" aria-hidden="true" />
            </button>
            <Transition name="fade">
              <div
                v-show="openPopover === 'account'"
                id="blog-account-menu"
                class="header-popover-panel account-panel"
                :inert="openPopover !== 'account'"
              >
                <strong class="account-name">{{ session.user.nickname }}</strong>
                <router-link to="/account" class="header-popover-item" @click="openPopover = ''">
                  个人中心
                </router-link>
                <button type="button" class="header-popover-item" :disabled="signingOut" @click="signOut">
                  {{ signingOut ? '正在退出…' : '退出登录' }}
                </button>
              </div>
            </Transition>
          </template>
          <router-link v-else to="/login" class="account-trigger login-link">
            <i class="nav-item-icon iconfont icon-user" aria-hidden="true" /> 登录
          </router-link>
        </div>
      </div>
    </div>
  </header>

  <ElDrawer
    id="blog-mobile-drawer"
    v-model="mobileNavVisible"
    title="导航"
    direction="rtl"
    size="min(84vw, 340px)"
    class="blog-nav-drawer"
    modal-class="blog-nav-overlay"
    header-class="blog-nav-drawer-header"
    body-class="blog-nav-drawer-body"
    :append-to-body="true"
    :lock-scroll="false"
    :show-close="false"
    @close="mobileNavVisible = false"
  >
    <template #header="{ close }">
      <strong>导航</strong>
      <button type="button" class="drawer-close" aria-label="关闭栏目菜单" @click="close">×</button>
    </template>
    <nav class="drawer-nav" aria-label="博客栏目">
      <div v-for="group in drawerGroups" :key="group.label">
        <h2>{{ group.label }}</h2>
        <div class="drawer-links">
          <component
            :is="item.href ? 'a' : RouterLink"
            v-for="item in group.links"
            :key="item.label"
            v-bind="item.href ? { href: item.href, target: '_blank', rel: 'noopener noreferrer' } : { to: item.to }"
            class="drawer-link"
            @click="mobileNavVisible = false"
          >
            <svg v-if="item.icon === 'fire'" class="nav-item-icon" aria-hidden="true">
              <use href="#blog-nav-fire" />
            </svg>
            <i v-else :class="['nav-item-icon', 'iconfont', item.icon]" aria-hidden="true" />
            {{ item.label }} <span v-if="item.href" aria-label="在新标签页打开">↗</span>
          </component>
        </div>
      </div>
    </nav>
    <div class="drawer-tools">
      <button
        type="button"
        :aria-label="isDark ? '切换到浅色模式' : '切换到深色模式'"
        @click="themeStore.toggle"
      >
        <span aria-hidden="true">{{ isDark ? '☾' : '☀' }}</span>
        {{ isDark ? '深色' : '浅色' }}
      </button>
      <template v-if="currentTrack">
        <button
          type="button"
          @mouseenter="audioPreload = 'metadata'"
          @focus="audioPreload = 'metadata'"
          class="drawer-track"
          :class="{ buffering: isBuffering }"
          :aria-label="`${playLabel} ${currentTrack.title} ${trackDetails(currentTrack)}`.trim()"
          @click="togglePlay"
        >
          <i aria-hidden="true" class="iconfont" :class="isPlaying ? 'icon-zanting' : 'icon-play-full'" />
          <span class="music-panel-info">
            <span class="music-panel-name">{{ currentTrack.title }}</span>
            <span v-if="currentTrack.artist || currentTrack.album" class="music-panel-artist">
              {{ trackDetails(currentTrack) }}
            </span>
          </span>
        </button>
        <button type="button" aria-label="下一首" @click="nextTrack">
          <i aria-hidden="true" class="iconfont icon-next" />
        </button>
      </template>
    </div>
  </ElDrawer>
</template>

<style scoped>
.site-header {
  --header-action: var(--blog-on-image);
  --header-secondary: var(--blog-on-image);
  --header-hover: rgba(255, 255, 255, 0.15);
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 100;
  background: transparent;
  border-bottom: none;
  transition:
    background 0.3s,
    box-shadow 0.3s;
}
.site-header.solid {
  --header-action: var(--blog-text);
  --header-secondary: var(--blog-text2);
  --header-hover: var(--blog-hover);
  background: color-mix(in srgb, var(--blog-card) 95%, transparent);
  backdrop-filter: blur(8px);
  box-shadow: 0 1px var(--blog-hairline);
}
html.dark .site-header::before {
  position: absolute;
  inset: 0;
  z-index: -1;
  background: linear-gradient(180deg, rgb(0 0 0 / 82%), rgb(0 0 0 / 68%));
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.3s;
  content: '';
}
html.dark .site-header:not(.solid)::before {
  opacity: 1;
}
.header-inner {
  --desktop-header-padding: 24px;
  max-width: 1168px;
  margin: 0 auto;
  padding: 0 var(--desktop-header-padding);
  height: 58px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) max-content minmax(0, 1fr);
  align-items: center;
  column-gap: 12px;
}
.site-title {
  display: flex;
  align-items: center;
  gap: 8px;
  justify-self: start;
  min-width: 0;
  max-width: min(100%, 240px);
  font-family: var(--blog-serif);
  font-size: 16px;
  font-weight: 800;
  color: var(--header-action);
}
.site-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.brand-mark {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  line-height: 0;
}
.brand-mark svg {
  width: 28px;
  height: 28px;
  display: block;
}
.nav-desktop {
  display: flex;
  align-items: center;
  gap: 4px;
  width: max-content;
}
.nav-icon-definitions {
  position: absolute;
}
.nav-item-icon {
  width: 14px;
  height: 14px;
  flex: 0 0 14px;
  font-size: 14px;
  line-height: 1;
}
.nav-link {
  border: 0;
  background: transparent;
  font-family: inherit;
  font-size: 13px;
  line-height: 1;
  color: var(--header-secondary);
  text-decoration: none;
  height: 36px;
  padding: 0 8px;
  border-radius: 12px;
  white-space: nowrap;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  box-sizing: border-box;
  transition:
    color 0.2s,
    background 0.2s;
}
.nav-link:hover,
.nav-link[aria-expanded='true'],
.nav-link.router-link-exact-active {
  color: var(--header-action);
  background: var(--header-hover);
}
.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  justify-self: end;
}

.header-popover {
  position: relative;
  flex-shrink: 0;
}
.nav-chevron {
  width: 6px;
  height: 6px;
  margin: 0 1px 3px 3px;
  border: solid currentColor;
  border-width: 0 1px 1px 0;
  transform: rotate(45deg);
  transition: transform 220ms ease;
}
.nav-link[aria-expanded='true'] .nav-chevron {
  transform: translateY(3px) rotate(225deg);
}
#blog-explore-menu {
  transform-origin: top right;
}
/* 衔接按钮与菜单，左右各多留 8px 方便斜向移入。 */
#blog-explore-menu::before {
  content: '';
  position: absolute;
  inset: -10px -8px auto;
  height: 12px;
}
.explore-enter-active,
.explore-leave-active {
  transition: opacity 180ms ease, transform 200ms cubic-bezier(.2, .75, .25, 1);
}
.explore-leave-active {
  pointer-events: none;
  transition-duration: 140ms;
}
.explore-enter-from,
.explore-leave-to {
  opacity: 0;
  transform: translateY(-5px) scale(.97);
}
.header-popover-panel {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  z-index: 2;
  display: grid;
  min-width: 128px;
  padding: 6px;
  border: 1px solid var(--blog-border);
  border-radius: 10px;
  background: var(--blog-card);
  color: var(--blog-text);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.14);
}
.account-panel {
  width: 168px;
}
.account-name {
  padding: 7px 9px;
  overflow-wrap: anywhere;
  border-bottom: 1px solid var(--blog-border);
  font-size: 14px;
}
.header-popover-item {
  display: flex;
  align-items: center;
  gap: 5px;
  min-height: 44px;
  padding: 0 9px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--blog-text);
  font: inherit;
  font-size: 14px;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
}
.header-popover-item:hover,
.header-popover-item.router-link-exact-active {
  background: var(--blog-hover);
}
.header-popover-item:disabled {
  color: var(--blog-text3);
  cursor: wait;
}
.account-trigger {
  display: grid;
  place-items: center;
  min-width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 22px;
  background: transparent;
  color: var(--header-action);
  font: inherit;
  text-decoration: none;
  cursor: pointer;
}
.account-trigger img,
button.account-trigger .iconfont {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border: 1px solid var(--blog-border);
  border-radius: 50%;
  background: var(--blog-card);
  color: var(--blog-text);
  object-fit: cover;
}
.login-link {
  display: inline-flex;
  justify-content: center;
  align-items: center;
  gap: 4px;
  padding: 0 6px;
  font-size: 14px;
}

/* 迷你播放器 */
.mini-player-wrap {
  position: relative;
  flex-shrink: 0;
}
.mini-player {
  position: relative;
  display: grid;
  place-items: center;
  width: 44px;
  height: 36px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 12px;
  background: var(--header-hover);
  color: var(--header-action);
  font: inherit;
  cursor: pointer;
  transition: border-color 0.2s;
}
.mini-player:hover,
.mini-player[aria-expanded='true'] {
  border-color: currentColor;
}
.mini-player.is-playing::after {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  corner-shape: round;
  background: var(--blog-success-text);
  content: '';
  animation: playback-pulse 2s ease-in-out infinite alternate;
}
.buffering {
  animation: playback-pulse 0.55s ease-in-out infinite alternate;
}
@keyframes playback-pulse {
  from { opacity: 0.55; }
  to { opacity: 1; }
}

/* 音乐列表 */
.music-panel {
  display: flex;
  flex-direction: column;
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  width: min(320px, calc(100vw - 24px));
  max-height: min(400px, calc(100dvh - 72px));
  background: var(--blog-card);
  border: 1px solid var(--blog-border);
  border-radius: 16px;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.1);
  z-index: 200;
  overflow: hidden;
}
.music-panel-header {
  flex-shrink: 0;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  border-bottom: 1px solid var(--blog-border);
  font-size: 13px;
  font-weight: 600;
  color: var(--blog-text);
}
.music-panel-header .iconfont {
  font-size: 14px;
  margin-right: 4px;
}
.music-panel-controls {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 4px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--blog-border);
}
.player-btn {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  gap: 4px;
  min-height: 36px;
  padding: 0 8px;
  border: 0;
  border-radius: 8px;
  background: var(--blog-hover);
  color: var(--blog-text);
  font: 12px var(--blog-sans);
  cursor: pointer;
}
.player-btn:hover {
  color: var(--blog-accent);
}
.music-panel-count {
  font-variant-numeric: tabular-nums;
  font-size: 12px;
  color: var(--blog-text3);
  font-weight: 400;
}
.music-panel-list {
  min-height: 0;
  list-style: none;
  margin: 0;
  padding: 4px 0;
  max-height: 300px;
  overflow-y: auto;
}
.player-lyrics {
  flex-shrink: 0;
  padding: 8px 12px;
  max-height: 120px;
  overflow: auto;
  color: var(--blog-text);
  font-size: 12px;
  border-bottom: 1px solid var(--blog-border);
}
.player-lyrics p,
.player-lyrics pre {
  margin: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font: inherit;
}
.music-panel-item {
  width: 100%;
  border: 0;
  background: transparent;
  font: inherit;
  text-align: left;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  cursor: pointer;
  transition: background 0.12s;
}
.music-panel-item:hover {
  background: var(--blog-hover);
}
.music-panel-item.active {
  background: var(--blog-hover);
}
.music-panel-item.active .music-panel-name {
  color: var(--blog-accent);
  font-weight: 600;
}
.music-panel-cover {
  width: 36px;
  height: 36px;
  border-radius: 4px;
  object-fit: cover;
  flex-shrink: 0;
  border: 1px solid var(--blog-border);
}
.music-panel-cover.iconfont {
  display: grid;
  place-items: center;
  background: var(--blog-hover);
  color: var(--blog-text3);
}
.music-panel-info {
  flex: 1;
  min-width: 0;
}
.music-panel-name {
  display: block;
  font-size: 13px;
  color: var(--blog-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.music-panel-artist {
  display: block;
  font-size: 11px;
  color: var(--blog-text3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.playing-icon {
  font-size: 14px;
  color: var(--blog-accent);
  flex-shrink: 0;
}
.fade-enter-active,
.fade-leave-active {
  transition:
    opacity 0.15s,
    transform 0.15s;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

/* 明暗模式切换 */
.theme-switch {
  --toggle-size: 9px;
  --container-width: 5.625em;
  --container-height: 2.5em;
  --container-radius: 6.25em;
  --container-light-bg: #3d7eae;
  --container-night-bg: #1d1f2c;
  --circle-container-diameter: 3.375em;
  --sun-moon-diameter: 2.125em;
  --sun-bg: #ecca2f;
  --moon-bg: #c4c9d1;
  --spot-color: #959db1;
  --circle-container-offset: calc(
    (var(--circle-container-diameter) - var(--container-height)) / 2 * -1
  );
  --stars-color: #fff;
  --clouds-color: #f3fdff;
  --back-clouds-color: #aacadf;
  --transition: 0.5s cubic-bezier(0, -0.02, 0.4, 1.25);
  --circle-transition: 0.3s cubic-bezier(0, -0.02, 0.35, 1.17);
  display: inline-flex;
  align-items: center;
  line-height: 1;
  flex-shrink: 0;
}
.theme-switch,
.theme-switch *,
.theme-switch *::before,
.theme-switch *::after {
  box-sizing: border-box;
  margin: 0;
  padding: 0;
  font-size: var(--toggle-size);
}
.theme-switch__container {
  width: var(--container-width);
  height: var(--container-height);
  background-color: var(--container-light-bg);
  border-radius: var(--container-radius);
  overflow: hidden;
  cursor: pointer;
  box-shadow:
    0 -0.062em 0.062em rgba(0, 0, 0, 0.25),
    0 0.062em 0.125em rgba(255, 255, 255, 0.94);
  transition: background-color var(--transition);
  position: relative;
}
.theme-switch__container::before {
  content: '';
  position: absolute;
  z-index: 1;
  inset: 0;
  box-shadow:
    0 0.05em 0.187em rgba(0, 0, 0, 0.25) inset,
    0 0.05em 0.187em rgba(0, 0, 0, 0.25) inset;
  border-radius: var(--container-radius);
}
.theme-switch__checkbox {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}
.theme-switch__checkbox:focus-visible + .theme-switch__container {
  outline: 2px solid currentColor;
  outline-offset: -1px;
}
.theme-switch__circle-container {
  width: var(--circle-container-diameter);
  height: var(--circle-container-diameter);
  background-color: rgba(255, 255, 255, 0.1);
  position: absolute;
  left: var(--circle-container-offset);
  top: var(--circle-container-offset);
  border-radius: var(--container-radius);
  box-shadow:
    inset 0 0 0 3.375em rgba(255, 255, 255, 0.1),
    inset 0 0 0 3.375em rgba(255, 255, 255, 0.1),
    0 0 0 0.625em rgba(255, 255, 255, 0.1),
    0 0 0 1.25em rgba(255, 255, 255, 0.1);
  display: flex;
  transition: left var(--circle-transition);
  pointer-events: none;
}
.theme-switch__sun-moon-container {
  pointer-events: auto;
  position: relative;
  z-index: 2;
  width: var(--sun-moon-diameter);
  height: var(--sun-moon-diameter);
  margin: auto;
  border-radius: var(--container-radius);
  background-color: var(--sun-bg);
  box-shadow:
    0.062em 0.062em 0.062em 0 rgba(254, 255, 239, 0.61) inset,
    0 -0.062em 0.062em 0 #a1872a inset;
  filter: drop-shadow(0.062em 0.125em 0.125em rgba(0, 0, 0, 0.25))
    drop-shadow(0 0.062em 0.125em rgba(0, 0, 0, 0.25));
  overflow: hidden;
  transition: background-color var(--transition);
}
.theme-switch__moon {
  transform: translateX(100%);
  width: 100%;
  height: 100%;
  background-color: var(--moon-bg);
  border-radius: inherit;
  box-shadow:
    0.062em 0.062em 0.062em 0 rgba(254, 255, 239, 0.61) inset,
    0 -0.062em 0.062em 0 #969696 inset;
  transition: transform var(--transition);
  position: relative;
}
.theme-switch__spot {
  position: absolute;
  top: 0.75em;
  left: 0.312em;
  width: 0.75em;
  height: 0.75em;
  border-radius: var(--container-radius);
  background-color: var(--spot-color);
  box-shadow: 0 0.0312em 0.062em rgba(0, 0, 0, 0.25) inset;
}
.theme-switch__spot:nth-of-type(2) {
  width: 0.375em;
  height: 0.375em;
  top: 0.937em;
  left: 1.375em;
}
.theme-switch__spot:nth-last-of-type(3) {
  width: 0.25em;
  height: 0.25em;
  top: 0.312em;
  left: 0.812em;
}
.theme-switch__clouds {
  width: 1.25em;
  height: 1.25em;
  background-color: var(--clouds-color);
  border-radius: var(--container-radius);
  position: absolute;
  bottom: -0.625em;
  left: 0.312em;
  box-shadow:
    0.937em 0.312em var(--clouds-color),
    -0.312em -0.312em var(--back-clouds-color),
    1.437em 0.375em var(--clouds-color),
    0.5em -0.125em var(--back-clouds-color),
    2.187em 0 var(--clouds-color),
    1.25em -0.062em var(--back-clouds-color),
    2.937em 0.312em var(--clouds-color),
    2em -0.312em var(--back-clouds-color),
    3.625em -0.062em var(--clouds-color),
    2.625em 0 var(--back-clouds-color),
    4.5em -0.312em var(--clouds-color),
    3.375em -0.437em var(--back-clouds-color),
    4.625em -1.75em 0 0.437em var(--clouds-color),
    4em -0.625em var(--back-clouds-color),
    4.125em -2.125em 0 0.437em var(--back-clouds-color);
  transition: bottom 0.5s cubic-bezier(0, -0.02, 0.4, 1.25);
}
.theme-switch__stars-container {
  position: absolute;
  color: var(--stars-color);
  top: -100%;
  left: 0.312em;
  width: 2.75em;
  height: auto;
  transition:
    top var(--transition),
    transform var(--transition);
}
.theme-switch__checkbox:checked + .theme-switch__container {
  background-color: var(--container-night-bg);
}
.theme-switch__checkbox:checked
  + .theme-switch__container
  .theme-switch__circle-container {
  left: calc(
    100% - var(--circle-container-offset) - var(--circle-container-diameter)
  );
}
.theme-switch__checkbox:checked
  + .theme-switch__container
  .theme-switch__circle-container:hover {
  left: calc(
    100% - var(--circle-container-offset) - var(--circle-container-diameter) -
      0.187em
  );
}
.theme-switch__circle-container:hover {
  left: calc(var(--circle-container-offset) + 0.187em);
}
.theme-switch__checkbox:checked + .theme-switch__container .theme-switch__moon {
  transform: translate(0);
}
.theme-switch__checkbox:checked
  + .theme-switch__container
  .theme-switch__clouds {
  bottom: -4.062em;
}
.theme-switch__checkbox:checked
  + .theme-switch__container
  .theme-switch__stars-container {
  top: 50%;
  transform: translateY(-50%);
}

/* 移动端 */
.mobile-menu-btn {
  position: relative;
  display: none;
  width: 44px;
  height: 44px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--header-action);
  cursor: pointer;
}
.bar,
.bar::before,
.bar::after {
  position: absolute;
  width: 18px;
  height: 2px;
  border-radius: 2px;
  background: currentColor;
  transition:
    transform 0.28s cubic-bezier(0.22, 1, 0.36, 1),
    background-color 0.2s ease,
    opacity 0.2s ease;
}
.bar {
  top: 21px;
  left: 13px;
}
.bar::before,
.bar::after {
  left: 0;
  content: '';
}
.bar::before {
  top: -6px;
}
.bar::after {
  top: 6px;
}
/* 汉堡变叉：打开时上下两条横线旋转交叉成叉，中间一条淡出；关闭时反向还原。 */
.mobile-menu-btn.is-open .bar {
  background-color: transparent;
}
.mobile-menu-btn.is-open .bar::before {
  transform: translateY(6px) rotate(45deg);
}
.mobile-menu-btn.is-open .bar::after {
  transform: translateY(-6px) rotate(-45deg);
}

.site-header.compact .nav-desktop,
.site-header.compact .theme-switch {
  position: absolute;
  visibility: hidden;
  opacity: 0;
  pointer-events: none;
}
.site-header.compact .music-panel {
  position: absolute;
  top: 60px;
  right: 12px;
}
.site-header.compact .mini-player-wrap {
  position: static;
}
.site-header.compact .header-right {
  gap: 4px;
}
.site-header.compact .mobile-menu-btn {
  display: block;
}
.site-header.compact .header-inner {
  display: flex;
  justify-content: space-between;
  padding: 0 12px;
}

/* 页面由 html 滚动，抽屉收回后再恢复背景滚动。 */
:global(html:has(.blog-nav-drawer.open, .blog-nav-overlay.el-drawer-fade-leave-active)) {
  overflow-y: hidden;
  scrollbar-gutter: stable;
}
:global(.blog-nav-overlay.el-drawer-fade-enter-active) {
  --el-transition-duration: 260ms;
}
:global(.blog-nav-overlay.el-drawer-fade-leave-active) {
  --el-transition-duration: 200ms;
}
:global(.blog-nav-overlay.el-drawer-fade-enter-from),
:global(.blog-nav-overlay.el-drawer-fade-leave-to) {
  opacity: 0;
}
:global(.blog-nav-drawer.el-drawer) {
  --el-drawer-bg-color: var(--blog-card);
  border-radius: 16px 0 0 16px;
  color: var(--blog-text);
  transition-property: transform;
  transition-timing-function: cubic-bezier(0.22, 1, 0.36, 1);
}
:global(.blog-nav-overlay.el-drawer-fade-leave-active .blog-nav-drawer) {
  transition-timing-function: ease-in;
}
:global(.blog-nav-drawer-header.el-drawer__header) {
  margin-bottom: 0;
  padding: max(8px, env(safe-area-inset-top)) max(12px, env(safe-area-inset-right)) 0 18px;
  color: var(--blog-text);
}
:global(.blog-nav-drawer-body.el-drawer__body) {
  padding: 6px max(12px, env(safe-area-inset-right)) max(16px, env(safe-area-inset-bottom)) 12px;
  overscroll-behavior: contain;
}
.drawer-close {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--blog-text2);
  font: 26px/1 var(--blog-sans);
  cursor: pointer;
}
.drawer-nav {
  display: grid;
  gap: 12px;
}
.drawer-nav h2 {
  margin: 0 0 4px;
  padding-inline: 8px;
  color: var(--blog-text3);
  font-size: 13px;
  font-weight: 500;
}
.drawer-links {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
}
.drawer-link,
.drawer-tools button {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 8px;
  border: 0;
  border-radius: 8px;
  color: var(--blog-text);
  font: inherit;
  font-size: 14px;
  text-decoration: none;
}
.drawer-link:hover,
.drawer-link:active,
.drawer-link.router-link-exact-active,
.drawer-close:hover,
.drawer-close:active {
  background: var(--blog-hover);
}
.drawer-link:active,
.drawer-close:active,
.drawer-tools button:active {
  transform: scale(0.97);
}
.drawer-link.router-link-exact-active {
  font-weight: 600;
}
.drawer-tools {
  display: flex;
  gap: 6px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--blog-border);
}
.drawer-tools button {
  flex-shrink: 0;
  justify-content: center;
  min-width: 44px;
  background: var(--blog-hover);
  cursor: pointer;
}
.drawer-tools .drawer-track {
  flex-shrink: 1;
  min-width: 0;
  text-align: left;
}

@supports (corner-shape: squircle) {
  /* 主题切换开关内部图形、旋转唱片封面与用户头像保持正圆。 */
  .theme-switch,
  .theme-switch *,
  .theme-switch *::before,
  .theme-switch *::after,
  .account-trigger img,
  button.account-trigger .iconfont {
    corner-shape: round;
  }

  /* 弹出面板外圆角 = 内层菜单项圆角(6px) + 内边距(6px)，保持同心。 */
  .header-popover-panel {
    border-radius: 12px;
  }
}
</style>

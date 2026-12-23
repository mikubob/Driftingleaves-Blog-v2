<script setup>
/**
 * 评论与留言列表
 * 按讨论类型和父级编号加载会话，定位链接指向的回复并通知父组件更新。
 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getCommentPage, getMessagePage, deleteDiscussion } from '@/api/discussion.js'
import { isId, pageNumber } from '@/utils/request.js'
import { session, can } from '@/stores/session.js'
import { useResource } from '@/composables/useResource.js'
import { discussionView, formatDateTime } from '@/utils/format.js'
import ListPager from '@/components/common/ListPager.vue'
import LoadFailure from '@/components/common/LoadFailure.vue'
import ResourceState from '@/components/common/ResourceState.vue'
import SafeHtml from '@/components/common/SafeHtml.vue'

/** 按讨论类型加载评论或留言，传入父 ID 时显示对应的回复。 */
const props = defineProps({
  kind: String,
  articleId: String,
  articleAuthorId: String,
  parentId: { type: String, default: null },
  allowReply: { type: Boolean, default: true },
})
/** 通知父组件打开回复、更新总数或重新查询已变化的回复组。 */
const emit = defineEmits(['reply', 'total', 'changed'])
const route = useRoute()
const page = ref(1)
const expanded = ref([])
const loadedPage = ref(null)
const showAll = ref(false)
const activeContext = ref(null)
const highlightedId = ref('')
const error = ref('')
const deleting = ref(false)
let highlightTimer = null
const isComment = computed(() => props.kind === 'comments')
const itemPrefix = computed(() => isComment.value ? 'c' : 'msg')
const anchorPrefix = computed(() => isComment.value ? 'comment-' : 'message-')
const permissionPrefix = computed(() => isComment.value ? 'blog:comment:' : 'blog:message:')

const targetAnchorId = computed(() => {
  const hash = route.hash || ''
  return hash.startsWith(`#${anchorPrefix.value}`) ? hash.slice(1) : ''
})
const targetItemId = computed(() => {
  return targetAnchorId.value ? targetAnchorId.value.slice(anchorPrefix.value.length) : ''
})

// 若路由携带分页与根回复定位参数，顶层列表自动切到目标页并展开所属回复组。
watch(
  () => [route.query.discussionPage, route.query.rootParentId, targetItemId.value, props.parentId],
  ([rawPage, rawRoot]) => {
    if (props.parentId) {
      return
    }
    page.value = pageNumber(rawPage)
    if (isId(rawRoot) && !expanded.value.includes(rawRoot)) {
      expanded.value.push(rawRoot)
    }
  },
  { immediate: true }
)

// 切换读者或讨论时清空已追加的回复，不能残留上一位读者的私密或待审内容。
watch(() => [props.kind, props.articleId, props.parentId, session.user?.userId], () => {
  if (!props.parentId) {
    page.value = pageNumber(route.query.discussionPage)
    expanded.value = isId(route.query.rootParentId)
      ? [route.query.rootParentId]
      : []
  } else {
    page.value = 1
    expanded.value = []
  }
  loadedPage.value = null
  showAll.value = false
  activeContext.value = null
  error.value = ''
}, { flush: 'sync' })

const listing = useResource(
  () => [page.value, props.kind, props.articleId, props.parentId, session.user?.userId],
  (signal) => {
    const params = { page: page.value, pageSize: 10, parentId: props.parentId }
    if (isComment.value) {
      return getCommentPage(props.articleId, params, signal)
    }
    return getMessagePage(params, signal)
  },
)
/** 同步最新一页数据，回复列表翻页时追加到已有记录末尾，根列表同时上报总数。 */
watch(() => listing.data, (result) => {
  if (!result) {
    return
  }
  if (props.parentId && result.page > 1) {
    loadedPage.value = { ...result, records: [...loadedPage.value.records, ...result.records] }
    return
  }
  loadedPage.value = result
  if (!props.parentId) {
    emit('total', result.total)
  }
})
const currentPage = computed(() => isComment.value && !props.parentId ? listing.data : loadedPage.value)
const rows = computed(() => currentPage.value?.records.map(discussionView) || [])
const visibleRows = computed(() => props.parentId && !showAll.value ? rows.value.slice(0, 3) : rows.value)
const remaining = computed(() => BigInt(loadedPage.value?.total || '0') - BigInt(visibleRows.value.length))
/** 计算空列表文案，区分回复、文章评论与留言板。 */
const emptyText = computed(() => {
  if (props.parentId) {
    return '暂时没有可见回复'
  }
  return isComment.value ? '暂时没有内容' : '暂无留言'
})

/** 在目标回复组中继续翻页，找到目标后展开并滚动高亮。 */
watch(
  () => [rows.value, targetItemId.value],
  async ([list, targetId]) => {
    if (!targetId || !list.length) {
      return
    }
    const matched = list.some((item) => item.id === targetId)
    if (!matched) {
      const replies = loadedPage.value
      if (props.parentId && props.parentId === route.query.rootParentId
        && replies && replies.page === page.value && BigInt(replies.page) < BigInt(replies.totalPages)) {
        page.value = replies.page + 1
      }
      return
    }
    if (props.parentId && !showAll.value) {
      showAll.value = true
    }
    await nextTick()
    if (disposed || targetId !== targetItemId.value) {
      return
    }
    const el = document.getElementById(`${anchorPrefix.value}${targetId}`)
    if (!el) {
      return
    }
    el.scrollIntoView({ behavior: 'smooth', block: 'center' })
    highlightedId.value = targetId
    clearTimeout(highlightTimer)
    highlightTimer = setTimeout(() => {
      highlightedId.value = ''
    }, 2400)
  },
  { flush: 'post' }
)

let disposed = false
onBeforeUnmount(() => {
  disposed = true
  clearTimeout(highlightTimer)
})
const getInitial = (name) => name?.slice(0, 1) || '叶'
// 留言归属由服务端按当前会话计算，评论接口只提供作者 ID。
const isOwn = (item) => session.user && (isComment.value
  ? item.author?.userId === session.user.userId
  : item.isOwn)

function toggleReplies(item) {
  if (expanded.value.includes(item.id)) {
    expanded.value = expanded.value.filter((id) => id !== item.id)
  } else {
    expanded.value.push(item.id)
  }
}

function showMore() {
  if (!showAll.value) {
    showAll.value = true
    return
  }
  page.value = loadedPage.value.page + 1
}

/**
 * 删除互动记录并刷新列表。
 * @param {object} item 待删除的评论或留言
 * @returns {Promise<void>}
 */
async function doDelete(item) {
  if (deleting.value) {
    return
  }
  const userId = session.user?.userId
  deleting.value = true
  try {
    await ElMessageBox.confirm('确定删除这条内容及其全部子回复？删除后无法恢复。', '确认删除', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
    })
    if (disposed) {
      return
    }
    if (!userId || session.user?.userId !== userId) {
      ElMessage.warning('登录账号已变化，请重新确认。')
      return
    }
    error.value = ''
    await deleteDiscussion(props.kind, item.id)
    if (props.parentId) {
      // 删除一条回复也会删除它的后代，整组重新查询，避免残留已删除的回复和计数。
      loadedPage.value = null
      showAll.value = false
      activeContext.value = null
      emit('changed')
      if (page.value === 1) {
        await listing.reload()
      } else {
        page.value = 1
      }
    } else {
      await listing.reload()
    }
  } catch (failure) {
    if (failure !== 'cancel' && failure !== 'close') {
      error.value = failure.message || '删除失败，请重试。'
    }
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="discussion-list" :class="[isComment ? 'comment-tree' : 'msg-list', { 'discussion-replies': parentId }]">
    <p v-if="error" role="alert">{{ error }}</p>
    <div
      v-for="c in visibleRows"
      :id="anchorPrefix + c.id"
      :key="c.id"
      :class="[
        isComment ? 'comment-item' : 'msg-item-card',
        { 'discussion-reply': parentId, 'is-targeted': highlightedId === c.id },
      ]"
    >
      <div :class="itemPrefix + '-avatar'">
        <img v-if="c.avatar" :src="c.avatar" :class="itemPrefix + '-avatar-img'" alt="" loading="lazy" />
        <span v-else :class="itemPrefix + '-avatar-letter'">{{ getInitial(c.nickname) }}</span>
      </div>
      <div :class="itemPrefix + '-main'">
        <div :class="itemPrefix + '-head'">
          <span :class="itemPrefix + '-nick'">{{ c.nickname }}</span>
          <span v-if="isComment && articleAuthorId && c.author?.userId === articleAuthorId" class="c-badge badge-article-author">本文作者</span>
          <span v-if="c.siteAuthor" class="c-badge badge-site-author">本站作者</span>
          <span v-if="c.siteAdmin" class="c-badge badge-site-admin">管理员</span>
          <span v-if="parentId && c.replyTarget" class="c-reply-to">
            <button
              type="button"
              class="reply-target"
              :aria-expanded="activeContext === c.id"
              @click="activeContext = activeContext === c.id ? null : c.id"
            >
              <i class="iconfont icon-zhuanfa reply-icon" aria-hidden="true" />
              {{ c.replyTarget.nickname || '已删除的用户' }}
            </button>
          </span>
          <span v-if="!isComment && c.isSecret === 1" :class="itemPrefix + '-pending'">悄悄话</span>
          <span v-if="c.status === 2" :class="itemPrefix + '-pending'">未通过</span>
          <span v-if="c.status === 0" :class="itemPrefix + '-pending'">未审核</span>
          <span class="discussion-meta-item" aria-label="IP 属地">
            <svg class="discussion-meta-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
              <path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0118 0z" />
              <circle cx="12" cy="10" r="3" />
            </svg>
            {{ c.location || '未知' }}
          </span>
          <span class="discussion-meta-item" aria-label="操作系统">
            <svg class="discussion-meta-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
              <rect width="20" height="14" x="2" y="3" rx="2" />
              <path d="M8 21h8M12 17v4" />
            </svg>
            {{ c.userAgentOs || '未知' }}
          </span>
          <span class="discussion-meta-item" aria-label="浏览器">
            <svg class="discussion-meta-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
              <circle cx="12" cy="12" r="10" />
              <circle cx="12" cy="12" r="4" />
              <path d="M21.17 8H2.83M21.17 16H2.83M12 2a15.3 15.3 0 014 10 15.3 15.3 0 01-4 10 15.3 15.3 0 01-4-10 15.3 15.3 0 014-10z" />
            </svg>
            {{ c.userAgentBrowser || '未知' }}
          </span>
          <time :class="itemPrefix + '-date'" :datetime="c.createTime">{{ formatDateTime(c.createTime) }}</time>
        </div>
        <p v-if="activeContext === c.id && c.replyTarget" class="reply-quote">{{ c.replyTarget.content }}</p>
        <div v-if="isComment" class="c-body" style="white-space: pre-wrap">{{ c.content }}</div>
        <SafeHtml v-else-if="c.contentFormat === 1" class="msg-body" :html="c.htmlContent" />
        <div v-else class="msg-body" style="white-space: pre-wrap">{{ c.content }}</div>
        <div class="c-footer">
          <div class="c-actions">
            <button
              v-if="allowReply && c.replyable && can(permissionPrefix + 'create')"
              type="button"
              @click="emit('reply', c)"
            >回复</button>
            <button
              v-if="!parentId && c.replyCount !== '0'"
              type="button"
              :aria-expanded="expanded.includes(c.id)"
              @click="toggleReplies(c)"
            >{{ expanded.includes(c.id) ? '收起回复' : '查看回复' }}（{{ c.replyCount }}）</button>
            <button
              v-if="isOwn(c) && can(permissionPrefix + 'deleteOwn')"
              class="danger"
              type="button"
              :disabled="deleting"
              @click="doDelete(c)"
            >删除</button>
          </div>
        </div>
        <!-- 所有深度的回复只渲染这一层列表，不再递归嵌套。 -->
        <div v-if="!parentId && expanded.includes(c.id)" :class="isComment ? 'comment-children' : 'msg-children'">
          <DiscussionList
            :kind="kind"
            :article-id="articleId"
            :article-author-id="articleAuthorId"
            :parent-id="c.id"
            :allow-reply="allowReply"
            @reply="emit('reply', $event)"
            @changed="listing.reload()"
          />
        </div>
      </div>
    </div>
    <LoadFailure
      v-if="!isComment && listing.error"
      :title="parentId ? '回复暂时无法加载' : '留言暂时无法加载'"
      :description="listing.error"
      @retry="listing.reload"
    />
    <ResourceState v-else :resource="listing" />
    <p v-if="listing.data && !rows.length" class="empty-comment">
      {{ emptyText }}
    </p>
    <button
      v-if="parentId && remaining > 0 && !listing.error"
      class="replies-more"
      type="button"
      :disabled="listing.loading"
      @click="showMore"
    >{{ showAll ? '加载更多回复' : '展开剩余 ' + remaining + ' 条回复' }}</button>
    <ListPager v-if="!parentId && currentPage" :data="currentPage" @change="page = $event" />
  </div>
</template>
<style scoped src="@/assets/styles/discussion.scss"></style>

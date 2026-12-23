<script setup>
/**
 * 通用资源详情弹窗组件 - 封装按接口路径异步加载详情与统一弹窗展示框架
 * 自动管理请求竞态取消、加载态与失败重试，通过作用域插槽将详情数据透传给各业务详情弹窗。
 */
import { ref, watch } from 'vue'
import { useLatestRequest } from '@/composables/useList.js'
import { request } from '@/utils/request.js'
import RequestError from '@/components/common/RequestError.vue'

// 组件入参：详情接口路径、弹窗标题与尺寸、描述标签宽度及加载提示文案
const props = defineProps({
  path: { type: String, required: true },
  title: { type: String, required: true },
  width: { type: String, default: '640px' },
  labelWidth: { type: String, default: '110px' },
  loadingText: { type: String, default: '正在加载详情…' },
})

// 对外事件：close 在弹窗关闭或点击底部关闭按钮时通知父组件
defineEmits(['close'])

// 详情响应数据与防竞态请求控制器
const detail = ref(null)
const { run, loading, error } = useLatestRequest()

/**
 * 加载当前路径对应的资源详情
 * 切换记录或点击重试时先清空旧数据，并借助最新请求控制器屏蔽过期响应。
 *
 * @returns {Promise<void>} 详情请求执行结果
 */
function load() {
  // 1. 先清空旧详情，避免加载期间短暂展示上一条记录
  detail.value = null
  // 2. 发起可取消的详情请求并校验返回载荷是否有效
  return run(
    (signal) => request(props.path, { signal }),
    (result) => {
      if (!result.data) {
        throw new Error('详情数据异常，请重新加载。')
      }
      detail.value = result.data
    }
  )
}

// 监听详情路径变化并在首次挂载时立即拉取数据
watch(() => props.path, load, { immediate: true })
</script>

<template>
  <el-dialog :model-value="true" :title="title" :width="width" @close="$emit('close')">
    <div
      v-loading="loading"
      class="resource-detail"
      :style="{ '--detail-label-width': labelWidth }"
      :aria-busy="loading"
    >
      <p v-if="loading" role="status" class="muted-text">{{ loadingText }}</p>
      <RequestError :message="error" @retry="load" />
      <el-descriptions v-if="detail" :column="1" border>
        <slot :detail="detail" />
      </el-descriptions>
    </div>
    <template #footer>
      <el-button @click="$emit('close')">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.resource-detail {
  min-height: 100px;
  overflow-wrap: anywhere;
}
.resource-detail :deep(.el-descriptions__table) {
  table-layout: fixed;
}
.resource-detail :deep(.el-descriptions__label) {
  width: var(--detail-label-width);
}
.resource-detail :deep(.detail-text) {
  margin: 0;
  white-space: pre-wrap;
}
</style>

<script setup>
import { ref, watch } from 'vue'
import { useLatestRequest } from '@/composables/useLatestRequest.js'
import { request } from '@/utils/request.js'
import RequestError from '@/components/common/RequestError.vue'

/** 加载资源详情并显示弹窗，调用方提供展示字段。 */
const props = defineProps({
  path: { type: String, required: true },
  title: { type: String, required: true },
  width: { type: String, default: '640px' },
  labelWidth: { type: String, default: '110px' },
  loadingText: { type: String, default: '正在加载详情…' },
})
defineEmits(['close'])
const detail = ref(null)
const { run, loading, error } = useLatestRequest()

/** 切换记录或重试时清空旧资料，只展示当前路径的响应。 */
function load() {
  detail.value = null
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

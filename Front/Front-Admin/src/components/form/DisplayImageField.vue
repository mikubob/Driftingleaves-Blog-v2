<script setup>
/**
 * 展示图片表单项组件 - 封装公开展示图片的链接编辑、权限判断与直传能力
 * 基于 ImageUploadField 适配头像、友链图标、经历 Logo 等业务用途，自动匹配占位图标与上传接口。
 */
import { computed, ref } from 'vue'
import { Briefcase, Link, Picture, User } from '@element-plus/icons-vue'
import { uploadDisplayImage } from '@/api/file.js'
import { can } from '@/stores/session.js'
import ImageUploadField from '@/components/form/ImageUploadField.vue'

// 组件入参：字段标签、图片业务用途、输入框类型、自定义占位图标及禁用状态
const props = defineProps({
  label: { type: String, required: true },
  usage: { type: String, required: true },
  type: { type: String, default: 'url' },
  fallbackIcon: { type: Object, default: null },
  disabled: Boolean,
})

// 双向绑定模型：图片地址与父级共享的上传中状态，外加本地上传进度百分比
const url = defineModel({ type: String, required: true })
const uploading = defineModel('uploading', { type: Boolean, required: true })
const uploadPercentage = ref(null)

// 按图片业务用途派生的默认占位图标、头像模式标记及上传权限判断
const usageIcons = { AVATAR: User, LINK_AVATAR: Link, EXPERIENCE_LOGO: Briefcase }
const placeholderIcon = computed(() => props.fallbackIcon || usageIcons[props.usage] || Picture)
const isAvatar = computed(() => props.usage === 'AVATAR')
const canUpload = computed(() => can('blog:file:upload'))

/**
 * 上传选中的公开展示图片并回填地址
 * 执行权限与防重入校验后调用展示图上传接口，同步上报进度，并在头像上传后给出保存提示。
 *
 * @param {File} file 用户选择的图片文件对象
 * @returns {Promise<void>} 上传流程执行结果
 */
async function upload(file) {
  // 1. 守卫校验：无上传权限、禁用中或已有任务上传时直接拦截
  if (!canUpload.value || props.disabled || uploading.value) {
    return
  }

  // 2. 执行文件上传并实时更新进度条，成功后写回图片地址
  uploading.value = true
  try {
    url.value = await uploadDisplayImage(file, props.usage, (percentage) => {
      uploadPercentage.value = percentage
    })
    if (isAvatar.value) {
      ElMessage.success('头像已上传，保存资料后生效')
    }
  } catch (failure) {
    ElMessage.error(failure.message)
  } finally {
    // 3. 重置进度与上传状态，恢复表单可操作态
    uploadPercentage.value = null
    uploading.value = false
  }
}
</script>

<template>
  <ImageUploadField
    v-model="url"
    :label="label"
    :type="type"
    :fallback-icon="placeholderIcon"
    :can-upload="canUpload"
    :disabled="disabled"
    :uploading="uploading"
    :percentage="uploadPercentage"
    :is-avatar="isAvatar"
    @select="upload"
  />
</template>

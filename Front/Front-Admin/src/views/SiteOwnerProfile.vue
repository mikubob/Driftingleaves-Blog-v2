<script setup>
/**
 * 站长资料页面 - 提供后台公开站长名片信息的展示与维护界面
 * 维护首页、博客侧栏与简历页展示的公开昵称、一句话介绍、简介、头像、个人网站、GitHub、联系邮箱及所在地，并按权限控制编辑与上传。
 */
import { useFormError, nullable } from '@/utils/form.js'
import { useLatestRequest } from '@/composables/useList.js'
import * as profileApi from '@/api/profile.js'
import DisplayImageField from '@/components/form/DisplayImageField.vue'
import { onMounted, reactive, ref } from 'vue'
import { can } from '@/stores/session.js'
import RequestError from '@/components/common/RequestError.vue'

// 表单错误提示与站长资料表单数据
const { formError, reportFormError } = useFormError()
const form = reactive({
  nickname: '',
  tagline: '',
  description: '',
  avatar: '',
  website: '',
  publicEmail: '',
  githubUrl: '',
  location: '',
})

// 页面加载、提交保存及头像上传状态
const { run, loading, error } = useLatestRequest()
const saving = ref(false)
const uploading = ref(false)

/**
 * 加载站长公开资料并回填表单
 * 首次未配置时后端允许返回 null，表单保持初始空值等待填写。
 *
 * @returns {Promise<void>} 加载请求 Promise
 */
function load() {
  formError.value = ''
  return run(profileApi.getProfile, (result) => {
    // 尚未配置站长资料时接口返回 null，跳过回填
    if (result.data) {
      const data = result.data
      Object.assign(form, {
        nickname: data.nickname,
        tagline: data.tagline,
        description: data.description || '',
        avatar: data.avatar || '',
        website: data.website || '',
        publicEmail: data.publicEmail || '',
        githubUrl: data.githubUrl || '',
        location: data.location || '',
      })
    }
  })
}

/**
 * 提交保存站长公开资料
 * 可选空白字段转换为 null 后提交，保存期间阻止重复提交与图片上传并发冲突。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  if (loading.value || error.value || saving.value || uploading.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 组装站长资料字段并提交保存
    await profileApi.saveProfile({
      nickname: form.nickname,
      tagline: form.tagline,
      description: nullable(form.description),
      avatar: nullable(form.avatar),
      website: nullable(form.website),
      publicEmail: nullable(form.publicEmail),
      githubUrl: nullable(form.githubUrl),
      location: nullable(form.location),
    })
    // 2. 提示保存成功
    ElMessage.success('站长资料已保存')
  } catch (failure) {
    reportFormError(failure)
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <section v-loading="loading">
    <div class="page-header">
      <div class="title-with-tip">
        <h1>站长资料</h1>
        <el-tooltip content="填写的资料将公开显示在首页、博客侧栏和简历页" placement="right">
          <button type="button" class="inline-info-btn" aria-label="站长资料展示范围说明">
            <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2">
              <circle cx="12" cy="12" r="10" />
              <line x1="12" y1="16" x2="12" y2="12" />
              <line x1="12" y1="8" x2="12.01" y2="8" />
            </svg>
          </button>
        </el-tooltip>
      </div>
    </div>
    <RequestError :message="error" @retry="load" />
    <el-card v-if="!error" shadow="never">
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <div class="form-row">
          <label>
            公开昵称
            <el-input v-model="form.nickname" required maxlength="64" />
          </label>
          <label>
            一句话介绍
            <el-input v-model="form.tagline" maxlength="100" />
          </label>
        </div>
        <label>
          公开简介
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" />
        </label>
        <DisplayImageField
          usage="AVATAR"
          v-model="form.avatar"
          v-model:uploading="uploading"
          label="公开头像"
          :disabled="saving || !can('site:ownerProfile:update', true)"
        />
        <div class="form-row">
          <label>
            个人网站
            <el-input v-model="form.website" type="url" maxlength="2048" />
          </label>
          <label>
            GitHub 主页
            <el-input v-model="form.githubUrl" type="url" maxlength="2048" />
          </label>
        </div>
        <div class="form-row">
          <label>
            自愿公开的联系邮箱
            <el-input v-model="form.publicEmail" type="email" maxlength="254" />
          </label>
          <label>
            所在地
            <el-input v-model="form.location" maxlength="100" />
          </label>
        </div>
        <div>
          <el-button
            v-if="can('site:ownerProfile:update', true)"
            type="primary"
            native-type="submit"
            :loading="saving"
            :disabled="uploading"
          >
            保存站长资料
          </el-button>
        </div>
      </form>
    </el-card>
  </section>
</template>

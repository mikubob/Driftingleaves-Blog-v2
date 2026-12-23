<script setup>
/**
 * 站点配置页面 - 提供后台站点基础信息、评论策略与留言策略的展示与维护界面
 * 支持按配置分组标签页切换（站点信息 / 评论设置 / 留言设置），按权限控制保存按钮并支持公开可见性与审核开关配置。
 */
import { useFormError, nullable } from '@/utils/form.js'
import { useLatestRequest } from '@/composables/useList.js'
import * as settingApi from '@/api/setting.js'
import { onMounted, reactive, ref } from 'vue'
import { can } from '@/stores/session.js'
import RequestError from '@/components/common/RequestError.vue'

// 表单错误提示、当前配置分组键与请求/保存状态
const { formError, reportFormError } = useFormError()
const key = ref('site')
const { run, loading, error } = useLatestRequest()
const saving = ref(false)

// 站点配置表单数据模型（兼容站点信息与评论/留言开关两类分组字段）
const form = reactive({
  title: '',
  description: '',
  icp: '',
  publicSecurityRecord: '',
  startDate: null,
  enabled: true,
  reviewRequired: true,
  remark: '',
  isPublic: 1,
})

/**
 * 切换顶部配置分组标签页并加载该分组最新配置
 *
 * @param {'site'|'comment'|'message'} value 目标配置分组键
 * @returns {void}
 */
function selectTab(value) {
  key.value = value
  load()
}

/**
 * 加载当前选中分组的站点配置项并回填表单
 *
 * @returns {Promise<void>} 配置加载请求 Promise
 */
function load() {
  formError.value = ''
  return run(
    (signal) => settingApi.getSetting(key.value, signal),
    (result) => {
      Object.assign(form, result.data.configValue, {
        remark: result.data.description || '',
        isPublic: result.data.isPublic
      })
    }
  )
}

/**
 * 提交保存当前分组的配置内容
 * 按当前分组组装对应的 configValue 结构与公开标记，非站点基础信息分组固定不对外公开。
 *
 * @returns {Promise<void>} 保存完成后的 Promise
 */
async function save() {
  if (loading.value || error.value || saving.value) {
    return
  }
  formError.value = ''
  saving.value = true
  try {
    // 1. 按当前分组组装配置值对象并提交服务端保存
    const configValue =
      key.value === 'site'
        ? {
            title: form.title,
            description: form.description,
            icp: form.icp,
            publicSecurityRecord: form.publicSecurityRecord,
            startDate: form.startDate || null,
          }
        : { enabled: form.enabled, reviewRequired: form.reviewRequired }
    await settingApi.saveSetting(key.value, {
      configValue,
      description: nullable(form.remark),
      isPublic: key.value === 'site' ? form.isPublic : 0,
    })
    // 2. 保存成功后给出反馈提示
    ElMessage.success('配置已保存')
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
      <div>
        <h1>站点配置</h1>
      </div>
    </div>
    <div class="page-tabs">
      <button
        v-for="tab in [
          { key: 'site', label: '站点信息' },
          { key: 'comment', label: '评论设置' },
          { key: 'message', label: '留言设置' },
        ]"
        :key="tab.key"
        :class="{ active: key === tab.key }"
        :disabled="saving || loading"
        @click="selectTab(tab.key)"
      >
        {{ tab.label }}
      </button>
    </div>
    <RequestError :message="error" @retry="load" />
    <el-card v-if="!error" shadow="never">
      <form class="edit-form" @submit.prevent="save">
        <p v-if="formError" role="alert" class="error-text">{{ formError }}</p>
        <template v-if="key === 'site'">
          <label>
            站点标题
            <el-input v-model="form.title" required maxlength="100" />
          </label>
          <label>
            站点描述
            <el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" />
          </label>
          <div class="form-row">
            <label>
              ICP备案
              <el-input v-model="form.icp" maxlength="100" />
            </label>
            <label>
              公安备案
              <el-input v-model="form.publicSecurityRecord" maxlength="100" />
            </label>
          </div>
          <label>
            建站日期
            <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" />
          </label>
          <div class="switch-row">
            <span>公开站点信息</span>
            <el-switch v-model="form.isPublic" :active-value="1" :inactive-value="0" />
          </div>
        </template>
        <template v-else>
          <div class="switch-row">
            <div>
              <strong>开启{{ key === 'comment' ? '评论' : '留言' }}</strong>
              <p class="muted-text">关闭后限制新增和编辑，历史查询与管理仍保留。</p>
            </div>
            <el-switch v-model="form.enabled" />
          </div>
          <div class="switch-row">
            <div>
              <strong>新内容需审核</strong>
            </div>
            <el-switch v-model="form.reviewRequired" />
          </div>
        </template>
        <label>
          后台说明
          <el-input v-model="form.remark" type="textarea" maxlength="255" />
        </label>
        <div>
          <el-button
            v-if="can('blog:config:update')"
            type="primary"
            native-type="submit"
            :loading="saving"
          >
            保存配置
          </el-button>
        </div>
      </form>
    </el-card>
  </section>
</template>

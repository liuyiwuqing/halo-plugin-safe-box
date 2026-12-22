<script setup lang="ts">
import { computed, onScopeDispose, ref } from 'vue'
import { Dialog, Toast, VButton, VModal } from '@halo-dev/components'
import type { SafeBoxRule } from '../../api'
import type { SafeBoxGrant, SafeBoxGrantCreated } from '../../api/generated'
import {
  createGrant,
  deleteGrant,
  listGrants,
  revokeGrant,
  revokeRuleAccess,
} from '../../api/grants'

const props = defineProps<{ rule: SafeBoxRule }>()
const emit = defineEmits<{ changed: [] }>()
const visible = ref(false)
const loading = ref(false)
const saving = ref(false)
const revokingName = ref('')
const revokingAll = ref(false)
const deletingName = ref('')
const error = ref('')
const busy = computed(
  () => saving.value || !!revokingName.value || revokingAll.value || !!deletingName.value,
)
const grants = ref<SafeBoxGrant[]>([])
const page = ref(1)
const totalPages = ref(1)
const path = ref('')
const lifetime = ref(24)
const type = ref<'SHARE' | 'CODE'>('SHARE')
const created = ref<SafeBoxGrantCreated>()
const credential = computed(() =>
  created.value?.sharePath
    ? new URL(created.value.sharePath, window.location.origin).href
    : created.value?.credential || '',
)
const ruleName = computed(() => props.rule.metadata.name)
let listRequestId = 0

async function load() {
  const requestId = ++listRequestId
  loading.value = true
  error.value = ''
  try {
    const result = await listGrants(ruleName.value, page.value)
    if (requestId !== listRequestId) return
    // Halo 删除是异步的，删除中的记录仍会被列表返回，这里直接过滤掉。
    grants.value = (result.items || []).filter((item) => !item.metadata?.deletionTimestamp)
    totalPages.value = result.totalPages || 1
  } catch {
    if (requestId === listRequestId) error.value = '加载授权失败，请重试。'
  } finally {
    if (requestId === listRequestId) loading.value = false
  }
}

async function open() {
  if (busy.value || visible.value) return
  path.value = props.rule.spec.pathPatterns?.find((value) => !/[?*]/.test(value)) || ''
  created.value = undefined
  grants.value = []
  totalPages.value = 1
  type.value = 'SHARE'
  lifetime.value = 24
  page.value = 1
  visible.value = true
  await load()
}

async function changePage(nextPage: number) {
  if (loading.value || busy.value || nextPage < 1 || nextPage > totalPages.value) return
  page.value = nextPage
  await load()
}

async function create() {
  if (busy.value || created.value || props.rule.spec.enabled === false) return
  if (!/^\/(?!\/)/.test(path.value.trim()) || /[\\?*#]/.test(path.value)) {
    Toast.warning('请填写不含通配符和查询参数的具体资源路径')
    return
  }
  const hours = Number(lifetime.value)
  if (![1, 24, 168, 720].includes(hours)) {
    Toast.warning('请选择有效的授权期限')
    return
  }
  saving.value = true
  try {
    created.value = await createGrant({
      ruleName: ruleName.value,
      path: path.value.trim(),
      includeChildren: false,
      type: type.value,
      expiresAt: new Date(Date.now() + hours * 3600000).toISOString(),
    })
    page.value = 1
    await load()
    // 创建凭据后保留当前弹窗；刷新父列表会卸载组件并丢失这次唯一的凭据。
  } catch (cause) {
    Toast.error(errorMessage(cause, '创建失败，请确认该路径最终命中当前规则'))
  } finally {
    saving.value = false
  }
}

function revoke(grant: SafeBoxGrant) {
  if (busy.value) return
  Dialog.warning({
    title: '撤销这份授权？',
    description: '已兑换的访问权限也会失效，资源继续受规则保护。',
    confirmText: '撤销授权',
    cancelText: '取消',
    showCancel: true,
    confirmType: 'danger',
    onConfirm: async () => {
      if (busy.value || !visible.value) return
      revokingName.value = grant.metadata.name
      try {
        const revokedGrant = await revokeGrant(grant.metadata.name)
        grants.value = grants.value.map((item) =>
          item.metadata.name === grant.metadata.name ? revokedGrant : item,
        )
        if (created.value?.grant?.metadata.name === grant.metadata.name) created.value = undefined
        await load()
        Toast.success('授权已撤销')
      } catch (cause) {
        Toast.error(errorMessage(cause, '撤销失败'))
      } finally {
        revokingName.value = ''
      }
    },
  })
}

function remove(grant: SafeBoxGrant) {
  if (busy.value) return
  Dialog.warning({
    title: '删除这条授权记录？',
    description: '记录将被永久移除，已撤销的授权不会恢复。',
    confirmText: '删除',
    cancelText: '取消',
    showCancel: true,
    confirmType: 'danger',
    onConfirm: async () => {
      if (busy.value || !visible.value) return
      deletingName.value = grant.metadata.name
      try {
        await deleteGrant(grant.metadata.name)
        grants.value = grants.value.filter((item) => item.metadata.name !== grant.metadata.name)
        if (created.value?.grant?.metadata.name === grant.metadata.name) created.value = undefined
        await load()
        Toast.success('授权记录已删除')
      } catch (cause) {
        Toast.error(errorMessage(cause, '删除失败'))
      } finally {
        deletingName.value = ''
      }
    },
  })
}

function revokeAll() {
  if (busy.value) return
  Dialog.warning({
    title: '撤销全部已有授权？',
    description: '该规则的密码解锁、分享链接和访问码全部失效。知道密码的访客仍可重新验证。',
    confirmText: '全部撤销',
    cancelText: '取消',
    showCancel: true,
    confirmType: 'danger',
    onConfirm: async () => {
      if (busy.value || !visible.value) return
      revokingAll.value = true
      try {
        await revokeRuleAccess(ruleName.value)
        visible.value = false
        created.value = undefined
        listRequestId += 1
        emit('changed')
        Toast.success('已有授权已撤销')
      } catch (cause) {
        Toast.error(errorMessage(cause, '撤销失败'))
      } finally {
        revokingAll.value = false
      }
    },
  })
}

async function copy() {
  try {
    await navigator.clipboard.writeText(credential.value)
    Toast.success('已复制')
  } catch {
    Toast.warning('请从文本框手动复制')
  }
}

function status(grant: SafeBoxGrant) {
  if (grant.spec.revoked) return '已撤销'
  if (grant.spec.accessVersion !== (props.rule.spec.accessVersion || 'legacy')) return '已失效'
  return new Date(grant.spec.expiresAt).getTime() <= Date.now() ? '已到期' : '有效'
}

function close() {
  if (busy.value) return
  visible.value = false
  created.value = undefined
  listRequestId += 1
}

function errorMessage(cause: unknown, fallback: string) {
  const response = (cause as { response?: { data?: { detail?: string; message?: string } } })
    ?.response
  return response?.data?.detail || response?.data?.message || fallback
}

onScopeDispose(() => {
  listRequestId += 1
  created.value = undefined
})
</script>

<template>
  <VButton size="sm" color="neutral" variant="solid" @click="open">分享与授权</VButton>
  <VModal
    v-model:visible="visible"
    :title="`${rule.spec.displayName} · 分享与授权`"
    :width="800"
    :layer-closable="!busy"
    :before-close="() => !busy"
    @close="close"
  >
    <div class="safebox-access">
      <section v-permission="['plugin:safebox:rule:manage']" class="safebox-access__card">
        <header class="safebox-access__card-head">
          <div class="safebox-access__head-text">
            <h4 class="safebox-access__card-title">新建授权</h4>
            <p class="safebox-access__card-desc">
              授权仅限填写的资源，不包含子路径。链接和访问码到期或撤销后，资源仍受保护。
            </p>
          </div>
          <span class="safebox-access__tag">凭据仅显示一次</span>
        </header>

        <p v-if="rule.spec.enabled === false" class="safebox-access__notice">
          当前规则已停用，启用后才能创建授权。
        </p>

        <template v-if="!created">
          <div class="safebox-access__grid">
            <label class="safebox-access__field safebox-access__field--full">
              <span class="safebox-access__field-label">资源路径</span>
              <input
                v-model="path"
                :disabled="busy"
                type="text"
                aria-label="资源路径"
                placeholder="/upload/private/report.pdf"
              />
            </label>
            <label class="safebox-access__field">
              <span class="safebox-access__field-label">授权方式</span>
              <select v-model="type" :disabled="busy" aria-label="授权方式">
                <option value="SHARE">临时分享链接</option>
                <option value="CODE">独立访问码</option>
              </select>
            </label>
            <label class="safebox-access__field">
              <span class="safebox-access__field-label">有效期</span>
              <select v-model.number="lifetime" :disabled="busy" aria-label="有效期">
                <option :value="1">1 小时</option>
                <option :value="24">24 小时</option>
                <option :value="168">7 天</option>
                <option :value="720">30 天</option>
              </select>
            </label>
          </div>

          <div class="safebox-access__actions">
            <span class="safebox-access__actions-hint">创建后请立即复制，凭据不会再次展示。</span>
            <VButton
              color="primary"
              :disabled="busy || rule.spec.enabled === false"
              :loading="saving"
              @click="create"
              >创建授权</VButton
            >
          </div>
        </template>

        <div v-if="created" class="safebox-access__result">
          <p class="safebox-access__result-title">
            凭据仅显示一次，请复制保存。关闭后无法重新查看。
          </p>
          <textarea :value="credential" readonly aria-label="新建授权凭据" rows="3" />
          <div class="safebox-access__result-actions">
            <VButton
              size="sm"
              color="neutral"
              variant="solid"
              :disabled="busy"
              @click="created = undefined"
              >已保存，继续创建</VButton
            >
            <VButton size="sm" color="primary" @click="copy">复制</VButton>
          </div>
        </div>
      </section>

      <section class="safebox-access__card">
        <header class="safebox-access__card-head">
          <div class="safebox-access__head-text">
            <h4 class="safebox-access__card-title">授权记录</h4>
            <p class="safebox-access__card-desc">分享链接与访问码会在到期或被撤销后立即失效。</p>
          </div>
          <span v-if="grants.length" class="safebox-access__tag">{{ grants.length }} 条</span>
        </header>

        <p v-if="loading" class="safebox-access__placeholder">正在加载授权…</p>
        <div
          v-else-if="error"
          class="safebox-access__placeholder safebox-access__placeholder--error"
          role="alert"
        >
          <span>{{ error }}</span>
          <VButton size="sm" @click="load">重试</VButton>
        </div>
        <p v-else-if="!grants.length" class="safebox-access__placeholder">暂无分享或访问码授权。</p>
        <ul v-else class="safebox-access__grants">
          <li v-for="grant in grants" :key="grant.metadata.name" class="safebox-access__grant">
            <div class="safebox-access__grant-main">
              <strong
                class="safebox-access__grant-title"
                :class="{ 'safebox-access__grant-title--muted': status(grant) !== '有效' }"
                >{{ grant.spec.type === 'SHARE' ? '分享链接' : '访问码' }} ·
                {{ status(grant) }}</strong
              >
              <code class="safebox-access__grant-path">{{ grant.spec.path }}</code>
              <div class="safebox-access__grant-meta">
                <span>到期：{{ new Date(grant.spec.expiresAt).toLocaleString() }}</span>
                <span v-if="grant.spec.lastUsedAt">
                  最近兑换：{{ new Date(grant.spec.lastUsedAt).toLocaleString() }}
                </span>
              </div>
            </div>
            <div
              v-if="status(grant) === '有效' || status(grant) === '已撤销'"
              v-permission="['plugin:safebox:rule:manage']"
              class="safebox-access__grant-action"
            >
              <VButton
                v-if="status(grant) === '有效'"
                size="sm"
                color="danger"
                :disabled="busy"
                :loading="revokingName === grant.metadata.name"
                @click="revoke(grant)"
                >撤销</VButton
              >
              <VButton
                v-else
                size="sm"
                color="neutral"
                variant="solid"
                :disabled="busy"
                :loading="deletingName === grant.metadata.name"
                @click="remove(grant)"
                >删除</VButton
              >
            </div>
          </li>
        </ul>

        <div v-if="totalPages > 1" class="safebox-access__pagination">
          <VButton size="sm" :disabled="page <= 1 || loading || busy" @click="changePage(page - 1)"
            >上一页</VButton
          >
          <span class="safebox-access__pagination-text">{{ page }} / {{ totalPages }}</span>
          <VButton
            size="sm"
            :disabled="page >= totalPages || loading || busy"
            @click="changePage(page + 1)"
            >下一页</VButton
          >
        </div>
      </section>
    </div>
    <template #footer>
      <div class="safebox-access__footer">
        <VButton
          v-permission="['plugin:safebox:rule:manage']"
          color="danger"
          :disabled="busy"
          :loading="revokingAll"
          @click="revokeAll"
          >撤销全部已有授权</VButton
        >
        <VButton color="neutral" variant="solid" :disabled="busy" @click="close">关闭</VButton>
      </div>
    </template>
  </VModal>
</template>

<style scoped>
.safebox-access {
  display: grid;
  gap: 14px;
  color: var(--ui-color-foreground);
}

.safebox-access__card {
  display: grid;
  gap: 14px;
  padding: 14px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 10px;
  background: var(--ui-color-surface);
}

.safebox-access__card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.safebox-access__head-text {
  min-width: 0;
}

.safebox-access__card-title {
  margin: 0;
  font-size: 14px;
  font-weight: 650;
  line-height: 22px;
}

.safebox-access__card-desc {
  margin: 2px 0 0;
  font-size: 12px;
  line-height: 18px;
  color: var(--ui-color-foreground-muted);
}

.safebox-access__tag {
  flex: 0 0 auto;
  padding: 1px 8px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 999px;
  background: var(--ui-color-surface-subtle);
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 18px;
  white-space: nowrap;
}

.safebox-access__notice {
  margin: 0;
  padding: 8px 10px;
  border: 1px solid color-mix(in oklab, var(--ui-color-warning) 12%, transparent);
  border-radius: 8px;
  background: color-mix(in oklab, var(--ui-color-warning) 12%, transparent);
  color: var(--ui-color-warning);
  font-size: 12px;
  line-height: 18px;
}

.safebox-access__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.safebox-access__field {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 6px;
}

.safebox-access__field--full {
  grid-column: 1 / -1;
}

.safebox-access__field-label {
  color: var(--ui-color-foreground-secondary);
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
}

.safebox-access__field input,
.safebox-access__field select {
  width: 100%;
  min-width: 0;
  height: 36px;
  padding: 0 10px;
  border: 1px solid var(--ui-color-border-strong);
  border-radius: 6px;
  background: var(--ui-color-surface);
  color: var(--ui-color-foreground);
  font: inherit;
  font-size: 13px;
  outline: none;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

.safebox-access__field select {
  appearance: none;
  padding-right: 30px;
  background-image: url("data:image/svg+xml;charset=utf-8,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 12' fill='none' stroke='%236b7280' stroke-width='1.6'%3E%3Cpath d='M2.5 4.5 6 8l3.5-3.5'/%3E%3C/svg%3E");
  background-repeat: no-repeat;
  background-position: right 10px center;
  background-size: 12px 12px;
}

.safebox-access__field input:focus,
.safebox-access__field select:focus {
  border-color: var(--ui-color-primary);
  box-shadow: 0 0 0 2px color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
}

.safebox-access__field input:disabled,
.safebox-access__field select:disabled {
  background: var(--ui-color-surface-subtle);
  color: var(--ui-color-foreground-subtle);
  cursor: not-allowed;
}

.safebox-access__actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-top: 12px;
  border-top: 1px dashed var(--ui-color-surface-fill);
}

.safebox-access__actions-hint {
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 18px;
}

.safebox-access__result {
  display: grid;
  gap: 10px;
  padding: 12px;
  border: 1px solid color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-radius: 8px;
  background: color-mix(in oklab, var(--ui-color-success) 8%, transparent);
}

.safebox-access__result-title {
  margin: 0;
  color: var(--ui-color-primary);
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
}

.safebox-access__result textarea {
  width: 100%;
  padding: 8px 10px;
  border: 1px solid color-mix(in oklab, var(--ui-color-success) 30%, transparent);
  border-radius: 6px;
  background: var(--ui-color-surface);
  color: var(--ui-color-foreground);
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 12px;
  line-height: 18px;
  outline: none;
  resize: vertical;
}

.safebox-access__result-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  flex-wrap: wrap;
}

.safebox-access__placeholder {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 0;
  padding: 14px;
  border: 1px dashed var(--ui-color-border-strong);
  border-radius: 8px;
  background: var(--ui-color-surface-subtle);
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 20px;
}

.safebox-access__placeholder--error {
  border-color: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
  background: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
  color: var(--ui-color-danger);
}

.safebox-access__grants {
  display: grid;
  gap: 8px;
  max-height: 264px;
  margin: 0;
  padding: 0 3px 0 0;
  overflow-y: auto;
  list-style: none;
}

.safebox-access__grant {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface);
}

.safebox-access__grant-main {
  display: grid;
  min-width: 0;
  gap: 4px;
}

.safebox-access__grant-title {
  justify-self: start;
  padding: 1px 8px;
  border: 1px solid color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-radius: 999px;
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  color: var(--ui-color-success);
  font-size: 12px;
  font-weight: 650;
  line-height: 18px;
}

.safebox-access__grant-title--muted {
  border-color: var(--ui-color-surface-fill);
  background: var(--ui-color-surface-muted);
  color: var(--ui-color-foreground-muted);
}

.safebox-access__grant-path {
  overflow-wrap: anywhere;
  color: var(--ui-color-foreground-secondary);
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 12px;
  line-height: 18px;
}

.safebox-access__grant-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 12px;
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 18px;
}

.safebox-access__grant-action {
  flex: 0 0 auto;
}

.safebox-access__pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding-top: 2px;
}

.safebox-access__pagination-text {
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  line-height: 18px;
}

.safebox-access__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

@media (max-width: 640px) {
  .safebox-access__grid {
    grid-template-columns: 1fr;
  }

  .safebox-access__card-head,
  .safebox-access__grant {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>

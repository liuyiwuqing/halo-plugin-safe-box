<script setup lang="ts">
import type { Attachment } from '@halo-dev/api-client'
import {
  IconEye,
  IconEyeOff,
  IconLockPasswordLine,
  Toast,
  VButton,
  VLoading,
  VModal,
  VStatusDot,
} from '@halo-dev/components'
import { computed, onMounted, reactive, ref } from 'vue'
import { createSafeBoxRule, type SafeBoxRuleMatchPreviewItem } from '../api'
import {
  attachmentSafeBoxAccessMethods,
  buildAttachmentSafeBoxRuleRequestFromForm,
  createDefaultAttachmentSafeBoxRuleForm,
  getAttachmentProtectionCapability,
  getAttachmentDisplayName,
  normalizeRulePathPatterns,
  type AttachmentSafeBoxAccessMethodType,
} from './attachment-safe-box-rule-core'
import { useRuleMatchPreview } from '../views/console/use-rule-match-preview'

const props = defineProps<{
  attachment: Attachment
}>()

const emit = defineEmits<{
  close: []
}>()

const visible = ref(false)
const saving = ref(false)
const passwordVisible = ref(false)
const attachmentName = computed(() => getAttachmentDisplayName(props.attachment))
const protectionCapability = computed(() =>
  getAttachmentProtectionCapability(props.attachment.status?.permalink),
)
const attachmentPath = computed(() =>
  protectionCapability.value.supported ? protectionCapability.value.path : '',
)
const {
  preview: matchPreview,
  loading: previewLoading,
  error: previewError,
  refresh: fetchMatchPreview,
} = useRuleMatchPreview(attachmentPath)
const previewMatches = computed(() => matchPreview.value?.matches || [])
const previewFinalMatch = computed(
  () => previewMatches.value.find((match) => match.finalHit) || null,
)
const previewFinalRuleName = computed(() =>
  previewFinalMatch.value ? previewRuleDisplayName(previewFinalMatch.value) : '未命名规则',
)
const exactExistingRuleMatch = computed(
  () => previewMatches.value.find((match) => isExactAttachmentPathMatch(match)) || null,
)
const exactExistingRuleName = computed(() =>
  exactExistingRuleMatch.value
    ? previewRuleDisplayName(exactExistingRuleMatch.value)
    : '未命名规则',
)
const hasRuleHit = computed(() => !!previewFinalMatch.value)
const hasExactExistingRule = computed(() => !!exactExistingRuleMatch.value)
const submitDisabled = computed(
  () =>
    !attachmentPath.value ||
    previewLoading.value ||
    !!previewError.value ||
    !matchPreview.value ||
    hasExactExistingRule.value,
)
const form = reactive(createDefaultAttachmentSafeBoxRuleForm(props.attachment))
const selectedMethod = computed(
  () =>
    attachmentSafeBoxAccessMethods.find((method) => method.type === form.accessMethod) ||
    attachmentSafeBoxAccessMethods[0],
)

onMounted(() => {
  visible.value = true
})

function selectAccessMethod(type: AttachmentSafeBoxAccessMethodType) {
  form.accessMethod = type
}

function handleClose() {
  if (saving.value) {
    return
  }
  visible.value = false
  emit('close')
}

async function handleSubmit() {
  if (saving.value) return
  if (hasExactExistingRule.value) {
    Toast.warning('该附件路径已有启用保险箱规则，不能重复创建')
    return
  }
  if (submitDisabled.value) return
  if (!validateForm()) {
    return
  }

  const request = buildAttachmentSafeBoxRuleRequestFromForm(props.attachment, form)
  if (!request) {
    Toast.warning('当前访问方式配置不完整')
    return
  }

  saving.value = true
  try {
    await createSafeBoxRule(request)
    Toast.success(`已为「${attachmentName.value}」创建保险箱规则`)
    visible.value = false
    emit('close')
  } catch (error) {
    Toast.error(getErrorMessage(error, '创建保险箱规则失败'))
  } finally {
    saving.value = false
  }
}

function validateForm() {
  if (!attachmentPath.value) {
    Toast.warning(protectionCapability.value.reason)
    return false
  }
  if (!form.displayName.trim()) {
    Toast.warning('规则名称不能为空')
    return false
  }
  if (!normalizeRulePathPatterns(attachmentPath.value).length) {
    Toast.warning('至少填写一个保护路径')
    return false
  }
  if (form.accessMethod === 'password' && !form.password.trim()) {
    Toast.warning('访问密码不能为空')
    return false
  }
  const ttlSeconds = Number(form.ttlSeconds)
  if (
    ttlSeconds !== 0 &&
    (!Number.isInteger(ttlSeconds) || ttlSeconds < 60 || ttlSeconds > 604800)
  ) {
    Toast.warning('解锁有效期需为 60 至 604800 秒，或填 0 使用全局默认值')
    return false
  }
  return true
}

function editExistingRule() {
  const match = exactExistingRuleMatch.value
  if (!match?.ruleName) return
  const query = new URLSearchParams({ edit: match.ruleName, keyword: match.displayName || '' })
  window.location.assign(`/console/safe-box?${query}`)
  handleClose()
}

function previewRuleDisplayName(match: SafeBoxRuleMatchPreviewItem) {
  return match.displayName || match.ruleName || '未命名规则'
}

function previewMatchStatusText(match: SafeBoxRuleMatchPreviewItem) {
  return match.finalHit ? '最终命中' : `候选 #${match.rank || '-'}`
}

function previewMatchState(match: SafeBoxRuleMatchPreviewItem) {
  return match.finalHit ? 'success' : 'default'
}

function previewWarningTitle() {
  return hasExactExistingRule.value
    ? '已存在该附件的精确路径规则'
    : '已有父级或通配规则命中该附件路径'
}

function previewWarningDescription() {
  if (hasExactExistingRule.value) {
    return `精确规则为「${exactExistingRuleName.value}」，不能重复创建。`
  }
  return `最终生效规则为「${previewFinalRuleName.value}」，仍可创建当前附件的精确路径规则。`
}

function isExactAttachmentPathMatch(match: SafeBoxRuleMatchPreviewItem) {
  const [matchedPattern] = normalizeRulePathPatterns(match.matchedPattern || '')
  return (
    match.targetType === 'ATTACHMENT' &&
    !!matchedPattern &&
    matchedPattern === attachmentPath.value &&
    !hasPathWildcard(matchedPattern)
  )
}

function hasPathWildcard(pattern: string) {
  return pattern.includes('*') || pattern.includes('?')
}

function getErrorMessage(error: unknown, fallback: string) {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const response = (error as { response?: { data?: { detail?: string; message?: string } } })
      .response
    return response?.data?.detail || response?.data?.message || fallback
  }
  if (error instanceof Error) {
    return error.message
  }
  return fallback
}
</script>

<template>
  <VModal
    v-model:visible="visible"
    title="新增保险箱规则"
    :width="720"
    :layer-closable="!saving"
    mount-to-body
    @close="handleClose"
  >
    <div class="safe-box-attachment-modal">
      <section class="safe-box-attachment-modal__summary">
        <div class="safe-box-attachment-modal__icon">
          <IconLockPasswordLine />
        </div>
        <div class="safe-box-attachment-modal__summary-main">
          <div class="safe-box-attachment-modal__eyebrow">附件保护</div>
          <h3 class="safe-box-attachment-modal__title">{{ attachmentName }}</h3>
          <p class="safe-box-attachment-modal__path">
            {{ protectionCapability.path || '该附件暂无固定访问地址' }}
          </p>
        </div>
        <VStatusDot
          :state="attachmentPath ? 'success' : 'warning'"
          :text="attachmentPath ? '地址符合条件' : '不支持保护'"
        />
      </section>
      <p class="safe-box-attachment-preview__notice">{{ protectionCapability.reason }}</p>

      <section class="safe-box-attachment-modal__section">
        <div class="safe-box-attachment-modal__section-head">
          <h4>命中预览</h4>
          <p>核对全部保护对象的实际匹配结果，优先级更高的规则优先生效。</p>
        </div>

        <div class="safe-box-attachment-preview" aria-live="polite">
          <div v-if="previewLoading" class="safe-box-attachment-preview__loading">
            <VLoading />
          </div>

          <p
            v-else-if="previewError"
            class="safe-box-attachment-preview__notice safe-box-attachment-preview__notice--error"
          >
            {{ previewError }}
            <button type="button" @click="fetchMatchPreview">重试</button>
          </p>

          <template v-else-if="matchPreview">
            <div v-if="hasRuleHit" class="safe-box-attachment-preview__warning">
              <strong>{{ previewWarningTitle() }}</strong>
              <span>{{ previewWarningDescription() }}</span>
              <VButton
                v-if="hasExactExistingRule"
                size="sm"
                color="neutral"
                variant="solid"
                @click="editExistingRule"
                >编辑已有规则</VButton
              >
            </div>

            <div
              class="safe-box-attachment-preview__summary"
              :class="{ 'safe-box-attachment-preview__summary--empty': !previewMatches.length }"
            >
              <div>
                <span class="safe-box-attachment-preview__label">规范化路径</span>
                <code class="safe-box-attachment-preview__path">
                  {{ matchPreview.normalizedPath || '-' }}
                </code>
              </div>
              <div>
                <span class="safe-box-attachment-preview__label">最终规则</span>
                <strong class="safe-box-attachment-preview__final">
                  {{ previewFinalMatch ? previewRuleDisplayName(previewFinalMatch) : '未命中' }}
                </strong>
              </div>
              <div>
                <span class="safe-box-attachment-preview__label">排序</span>
                <strong>priority / specificity</strong>
              </div>
            </div>

            <div v-if="previewMatches.length" class="safe-box-attachment-preview__list">
              <article
                v-for="match in previewMatches"
                :key="`${match.rank}-${match.ruleName}`"
                class="safe-box-attachment-preview__item"
                :class="{ 'safe-box-attachment-preview__item--final': match.finalHit }"
              >
                <div class="safe-box-attachment-preview__item-main">
                  <div class="safe-box-attachment-preview__item-head">
                    <span class="safe-box-attachment-preview__rank">#{{ match.rank }}</span>
                    <VStatusDot
                      :state="previewMatchState(match)"
                      :text="previewMatchStatusText(match)"
                    />
                    <h5 class="safe-box-attachment-preview__name">
                      {{ previewRuleDisplayName(match) }}
                    </h5>
                  </div>
                  <code class="safe-box-attachment-preview__pattern">
                    {{ match.matchedPattern || '-' }}
                  </code>
                  <p v-if="match.description" class="safe-box-attachment-preview__description">
                    {{ match.description }}
                  </p>
                </div>

                <dl class="safe-box-attachment-preview__meta">
                  <div>
                    <dt>来源路径</dt>
                    <dd>{{ match.sourcePath || '-' }}</dd>
                  </div>
                  <div>
                    <dt>priority</dt>
                    <dd>{{ match.priority ?? 0 }}</dd>
                  </div>
                  <div>
                    <dt>specificity</dt>
                    <dd>{{ match.specificity ?? 0 }}</dd>
                  </div>
                </dl>
              </article>
            </div>

            <p v-else class="safe-box-attachment-preview__notice">没有启用规则命中该附件路径。</p>
          </template>

          <p v-else class="safe-box-attachment-preview__notice">
            {{ protectionCapability.reason }}
          </p>
        </div>
      </section>

      <section class="safe-box-attachment-modal__section">
        <div class="safe-box-attachment-modal__section-head">
          <h4>访问方式</h4>
          <p>选择该附件的访问校验方式。</p>
        </div>
        <div class="safe-box-access-methods">
          <button
            v-for="method in attachmentSafeBoxAccessMethods"
            :key="method.type"
            class="safe-box-access-method"
            :class="{ 'safe-box-access-method--active': method.type === form.accessMethod }"
            type="button"
            @click="selectAccessMethod(method.type)"
          >
            <span class="safe-box-access-method__label">{{ method.label }}</span>
            <span class="safe-box-access-method__description">{{ method.description }}</span>
          </button>
        </div>
      </section>

      <section class="safe-box-attachment-modal__section">
        <div class="safe-box-attachment-modal__section-head">
          <h4>规则配置</h4>
          <p>{{ selectedMethod.description }}</p>
        </div>
        <div class="safe-box-attachment-modal__grid">
          <label class="safe-box-field safe-box-field--wide">
            <span>规则名称</span>
            <input v-model="form.displayName" type="text" />
          </label>
          <label class="safe-box-field safe-box-field--wide">
            <span>保护路径</span>
            <textarea v-model="form.pathPatternsText" readonly rows="3"></textarea>
          </label>
          <label class="safe-box-field safe-box-field--wide">
            <span>公开解锁说明</span>
            <textarea
              v-model="form.description"
              rows="2"
              placeholder="此内容会展示给访客，请勿填写内部备注或密码"
            ></textarea>
          </label>
          <label
            v-if="form.accessMethod === 'password'"
            class="safe-box-field safe-box-field--wide"
          >
            <span>访问密码</span>
            <div class="safe-box-password-input">
              <input
                v-model="form.password"
                autocomplete="new-password"
                :type="passwordVisible ? 'text' : 'password'"
              />
              <button
                class="safe-box-password-input__toggle"
                type="button"
                :aria-label="passwordVisible ? '隐藏访问密码' : '显示访问密码'"
                :title="passwordVisible ? '隐藏访问密码' : '显示访问密码'"
                @click.stop="passwordVisible = !passwordVisible"
              >
                <IconEyeOff v-if="passwordVisible" />
                <IconEye v-else />
              </button>
            </div>
          </label>
          <label class="safe-box-field">
            <span>优先级</span>
            <input v-model.number="form.priority" type="number" />
          </label>
          <label class="safe-box-field">
            <span>解锁有效期（秒）</span>
            <input v-model.number="form.ttlSeconds" min="0" max="604800" type="number" />
            <span>填 0 使用全局默认值；自定义范围 60–604800 秒。</span>
          </label>
          <label class="safe-box-check">
            <input v-model="form.enabled" type="checkbox" />
            <span>创建后立即启用</span>
          </label>
        </div>
      </section>
    </div>

    <template #footer>
      <div class="safe-box-attachment-modal__footer">
        <VButton color="neutral" variant="solid" @click="handleClose">取消</VButton>
        <VButton :disabled="submitDisabled" :loading="saving" color="primary" @click="handleSubmit">
          {{ hasExactExistingRule ? '已存在规则' : '创建规则' }}
        </VButton>
      </div>
    </template>
  </VModal>
</template>

<style scoped>
.safe-box-attachment-modal {
  display: flex;
  flex-direction: column;
  gap: 18px;
  color: var(--ui-color-foreground);
}

.safe-box-attachment-modal__summary {
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) auto;
  align-items: center;
  gap: 14px;
  padding: 14px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface-subtle);
}

.safe-box-attachment-modal__icon {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  border-radius: 8px;
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-success) 14%, transparent);
}

.safe-box-attachment-modal__icon svg {
  width: 22px;
  height: 22px;
}

.safe-box-attachment-modal__summary-main {
  min-width: 0;
}

.safe-box-attachment-modal__eyebrow {
  font-size: 12px;
  line-height: 18px;
  color: var(--ui-color-foreground-muted);
}

.safe-box-attachment-modal__title {
  margin: 0;
  overflow: hidden;
  font-size: 16px;
  font-weight: 650;
  line-height: 24px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-attachment-modal__path {
  margin: 2px 0 0;
  overflow-wrap: anywhere;
  font-size: 12px;
  line-height: 18px;
  color: var(--ui-color-foreground-secondary);
}

.safe-box-attachment-modal__section {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.safe-box-attachment-modal__section-head h4 {
  margin: 0;
  font-size: 14px;
  font-weight: 650;
  line-height: 22px;
}

.safe-box-attachment-modal__section-head p {
  margin: 2px 0 0;
  font-size: 12px;
  line-height: 18px;
  color: var(--ui-color-foreground-muted);
}

.safe-box-access-methods {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 10px;
}

.safe-box-access-method {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px;
  text-align: left;
  cursor: pointer;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface);
}

.safe-box-access-method--active {
  border-color: var(--ui-color-primary);
  box-shadow: 0 0 0 2px color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
}

.safe-box-access-method__label {
  font-size: 13px;
  font-weight: 650;
  line-height: 20px;
}

.safe-box-access-method__description {
  font-size: 12px;
  line-height: 18px;
  color: var(--ui-color-foreground-muted);
}

.safe-box-attachment-preview {
  display: grid;
  min-width: 0;
  gap: 10px;
}

.safe-box-attachment-preview__loading {
  display: grid;
  min-height: 96px;
  place-items: center;
}

.safe-box-attachment-preview__notice,
.safe-box-attachment-preview__warning,
.safe-box-attachment-preview__summary,
.safe-box-attachment-preview__item {
  border-radius: 8px;
}

.safe-box-attachment-preview__notice {
  margin: 0;
  padding: 11px 12px;
  border: 1px dashed var(--ui-color-border-strong);
  background: var(--ui-color-surface-subtle);
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 20px;
}

.safe-box-attachment-preview__notice--error {
  border-color: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
  background: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
  color: var(--ui-color-danger);
}

.safe-box-attachment-preview__warning {
  display: grid;
  gap: 3px;
  padding: 12px;
  border: 1px solid var(--ui-color-warning);
  background: color-mix(in oklab, var(--ui-color-warning) 12%, transparent);
  color: var(--ui-color-warning);
  font-size: 13px;
  line-height: 20px;
}

.safe-box-attachment-preview__warning strong {
  color: var(--ui-color-warning);
  font-weight: 700;
}

.safe-box-attachment-preview__summary {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr) minmax(120px, 0.6fr);
  gap: 10px;
  padding: 12px;
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  background: var(--ui-color-surface-subtle);
}

.safe-box-attachment-preview__summary--empty {
  border-color: var(--ui-color-surface-fill);
  background: var(--ui-color-surface-subtle);
}

.safe-box-attachment-preview__label {
  display: block;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 17px;
}

.safe-box-attachment-preview__path,
.safe-box-attachment-preview__final,
.safe-box-attachment-preview__summary strong {
  display: block;
  max-width: 100%;
  margin-top: 4px;
  overflow: hidden;
  color: var(--ui-color-foreground);
  font-size: 13px;
  line-height: 19px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-attachment-preview__path,
.safe-box-attachment-preview__pattern {
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
}

.safe-box-attachment-preview__list {
  display: grid;
  gap: 10px;
}

.safe-box-attachment-preview__item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(220px, 0.62fr);
  gap: 12px;
  padding: 12px;
  border: 1px solid var(--ui-color-surface-fill);
  background: var(--ui-color-surface);
}

.safe-box-attachment-preview__item--final {
  border-color: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  background: color-mix(in oklab, var(--ui-color-success) 8%, transparent);
}

.safe-box-attachment-preview__item-main {
  min-width: 0;
}

.safe-box-attachment-preview__item-head {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 8px;
}

.safe-box-attachment-preview__rank {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  justify-content: center;
  min-width: 30px;
  height: 24px;
  padding: 0 7px;
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 999px;
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  color: var(--ui-color-primary);
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
}

.safe-box-attachment-preview__name {
  margin: 0;
  overflow: hidden;
  color: var(--ui-color-foreground);
  font-size: 13px;
  font-weight: 650;
  line-height: 20px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-attachment-preview__pattern {
  display: block;
  margin-top: 8px;
  overflow-wrap: anywhere;
  color: var(--ui-color-foreground-secondary);
  font-size: 12px;
  line-height: 18px;
}

.safe-box-attachment-preview__description {
  margin: 6px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 18px;
}

.safe-box-attachment-preview__meta {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
}

.safe-box-attachment-preview__meta div {
  min-width: 0;
}

.safe-box-attachment-preview__meta dt {
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 17px;
}

.safe-box-attachment-preview__meta dd {
  margin: 4px 0 0;
  overflow: hidden;
  color: var(--ui-color-foreground-secondary);
  font-size: 13px;
  line-height: 19px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-attachment-modal__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.safe-box-field {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
  color: var(--ui-color-foreground-secondary);
}

.safe-box-field--wide {
  grid-column: 1 / -1;
}

.safe-box-field input,
.safe-box-field textarea {
  width: 100%;
  min-width: 0;
  border: 1px solid var(--ui-color-border-strong);
  border-radius: 6px;
  background: var(--ui-color-surface);
  color: var(--ui-color-foreground);
  font: inherit;
  font-weight: 400;
  outline: none;
}

.safe-box-field input {
  height: 36px;
  padding: 0 10px;
}

.safe-box-password-input {
  position: relative;
  display: flex;
  align-items: center;
  min-width: 0;
}

.safe-box-password-input input {
  padding-right: 40px;
}

.safe-box-password-input__toggle {
  position: absolute;
  top: 50%;
  right: 4px;
  display: grid;
  width: 30px;
  height: 30px;
  padding: 0;
  place-items: center;
  color: var(--ui-color-foreground-muted);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 6px;
  transform: translateY(-50%);
}

.safe-box-password-input__toggle:hover,
.safe-box-password-input__toggle:focus-visible {
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  outline: none;
}

.safe-box-password-input__toggle svg {
  width: 16px;
  height: 16px;
}

.safe-box-field textarea {
  resize: vertical;
  padding: 8px 10px;
}

.safe-box-field input:focus,
.safe-box-field textarea:focus {
  border-color: var(--ui-color-primary);
  box-shadow: 0 0 0 2px color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
}

.safe-box-check {
  display: flex;
  grid-column: 1 / -1;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  line-height: 20px;
  color: var(--ui-color-foreground-secondary);
}

.safe-box-check input {
  width: 16px;
  height: 16px;
  accent-color: var(--ui-color-primary);
}

.safe-box-attachment-modal__footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

@media (max-width: 640px) {
  .safe-box-attachment-modal__summary {
    grid-template-columns: 40px minmax(0, 1fr);
  }

  .safe-box-attachment-modal__summary :deep(.status-dot) {
    grid-column: 1 / -1;
  }

  .safe-box-attachment-modal__grid {
    grid-template-columns: 1fr;
  }

  .safe-box-attachment-preview__summary,
  .safe-box-attachment-preview__item,
  .safe-box-attachment-preview__meta {
    grid-template-columns: 1fr;
  }
}
</style>

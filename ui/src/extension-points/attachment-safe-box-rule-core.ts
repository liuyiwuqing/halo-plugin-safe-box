import type { Attachment } from '@halo-dev/api-client'
import type { SafeBoxRuleRequest } from '../api'
import { normalizeRoutePattern } from '../views/console/route-tree'

// 表单用 0 表示继承插件默认值，请求中省略该字段。
export const ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS = 0
export const ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION = 'plugin:safebox:rule:manage'

export type AttachmentSafeBoxAccessMethodType = 'password'

export interface AttachmentSafeBoxRuleFormValue {
  accessMethod: AttachmentSafeBoxAccessMethodType
  displayName: string
  description: string
  enabled: boolean
  pathPatternsText: string
  password: string
  priority: number
  ttlSeconds: number
}

export interface AttachmentSafeBoxAccessMethod {
  type: AttachmentSafeBoxAccessMethodType
  label: string
  description: string
  buildRequest: (
    attachment: Attachment,
    form: AttachmentSafeBoxRuleFormValue,
  ) => SafeBoxRuleRequest | null
}

export const attachmentSafeBoxAccessMethods: AttachmentSafeBoxAccessMethod[] = [
  {
    type: 'password',
    label: '密码访问',
    description: '访问附件时要求输入独立密码。',
    buildRequest: buildPasswordAccessRuleRequest,
  },
]

export function resolveAttachmentRulePath(permalink?: string, baseOrigin = defaultBaseOrigin()) {
  const capability = getAttachmentProtectionCapability(permalink, baseOrigin)
  return capability.supported ? capability.path : ''
}

export function getAttachmentProtectionCapability(
  permalink?: string,
  baseOrigin = defaultBaseOrigin(),
) {
  const value = permalink?.trim()
  if (!value) {
    return { supported: false, path: '', reason: '该附件没有固定访问地址，无法配置保护。' }
  }
  try {
    const url = new URL(value, baseOrigin)
    const path = normalizeRoutePattern(url.pathname)
    if (!['http:', 'https:'].includes(url.protocol)) {
      return { supported: false, path, reason: '仅支持 HTTP 或 HTTPS 附件地址。' }
    }
    if (url.origin !== new URL(baseOrigin).origin || url.username || url.password) {
      return {
        supported: false,
        path,
        reason: '这是外部附件地址，访问不会经过当前 Halo，无法由保险箱保护。',
      }
    }
    if (path !== '/upload' && !path.startsWith('/upload/')) {
      return { supported: false, path, reason: '附件保护仅支持当前站点 /upload 下的路径。' }
    }
    return {
      supported: true,
      path,
      reason: '地址符合配置条件；实际保护要求该请求经过 Halo，代理或 CDN 直出需另行验证。',
    }
  } catch {
    return { supported: false, path: '', reason: '附件地址无效，无法配置保护。' }
  }
}

export function createDefaultAttachmentSafeBoxRuleForm(
  attachment: Attachment,
): AttachmentSafeBoxRuleFormValue {
  const displayName = getAttachmentDisplayName(attachment)
  const path = resolveAttachmentRulePath(attachment.status?.permalink)

  return {
    accessMethod: 'password',
    displayName: `${displayName} 保险箱规则`,
    description: '',
    enabled: true,
    pathPatternsText: path,
    password: '',
    priority: 0,
    ttlSeconds: ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS,
  }
}

export function buildAttachmentSafeBoxRuleRequest(
  attachment: Attachment,
  password: string,
  baseOrigin?: string,
): SafeBoxRuleRequest | null {
  return buildPasswordAccessRuleRequest(
    attachment,
    {
      ...createDefaultAttachmentSafeBoxRuleForm(attachment),
      password,
      pathPatternsText: resolveAttachmentRulePath(attachment.status?.permalink, baseOrigin),
    },
    baseOrigin,
  )
}

export function buildAttachmentSafeBoxRuleRequestFromForm(
  attachment: Attachment,
  form: AttachmentSafeBoxRuleFormValue,
) {
  const method = attachmentSafeBoxAccessMethods.find((item) => item.type === form.accessMethod)
  return method?.buildRequest(attachment, form) || null
}

export function getAttachmentDisplayName(attachment: Attachment) {
  return attachment.spec?.displayName || attachment.metadata?.name || '附件'
}

export function normalizeRulePathPatterns(value: string) {
  return value
    .split(/\r?\n|,/)
    .map((item) => normalizeRoutePattern(item))
    .filter(Boolean)
    .filter((item, index, items) => items.indexOf(item) === index)
}

function buildPasswordAccessRuleRequest(
  attachment: Attachment,
  form: AttachmentSafeBoxRuleFormValue,
  baseOrigin?: string,
): SafeBoxRuleRequest | null {
  const password = form.password.trim()
  const attachmentPath = resolveAttachmentRulePath(attachment.status?.permalink, baseOrigin)
  if (!password || !attachmentPath) {
    return null
  }
  const pathPatterns = [attachmentPath]

  return {
    displayName: form.displayName.trim() || `${getAttachmentDisplayName(attachment)} 保险箱规则`,
    description: form.description.trim(),
    enabled: form.enabled,
    targetType: 'ATTACHMENT',
    pathPatterns,
    password,
    priority: Number(form.priority) || 0,
    ttlSeconds: Number(form.ttlSeconds) || undefined,
  }
}

function defaultBaseOrigin() {
  if (typeof window !== 'undefined' && window.location?.origin) {
    return window.location.origin
  }
  return 'http://localhost'
}

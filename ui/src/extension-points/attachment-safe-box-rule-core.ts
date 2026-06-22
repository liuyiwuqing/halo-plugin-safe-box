import type { Attachment } from '@halo-dev/api-client'
import type { SafeBoxRuleRequest } from '../api'
import { normalizeRoutePattern } from '../views/console/route-tree'

export const ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS = 3600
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
  const value = permalink?.trim()
  if (!value) {
    return ''
  }

  const pathname = parsePermalinkPathname(value, baseOrigin)
  const normalizedPath = normalizeRoutePattern(pathname)
  return normalizedPath === '/' ? '' : normalizedPath
}

export function createDefaultAttachmentSafeBoxRuleForm(
  attachment: Attachment,
): AttachmentSafeBoxRuleFormValue {
  const displayName = getAttachmentDisplayName(attachment)
  const path = resolveAttachmentRulePath(attachment.status?.permalink)

  return {
    accessMethod: 'password',
    displayName: `${displayName} 保险箱规则`,
    description: `由附件列表为「${displayName}」创建`,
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
  return buildPasswordAccessRuleRequest(attachment, {
    ...createDefaultAttachmentSafeBoxRuleForm(attachment),
    password,
    pathPatternsText: resolveAttachmentRulePath(attachment.status?.permalink, baseOrigin),
  })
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
): SafeBoxRuleRequest | null {
  const password = form.password.trim()
  const attachmentPath = resolveAttachmentRulePath(attachment.status?.permalink)
  const pathPatterns = normalizeRulePathPatterns(attachmentPath || form.pathPatternsText)
  if (!password || !pathPatterns.length) {
    return null
  }

  return {
    displayName: form.displayName.trim() || `${getAttachmentDisplayName(attachment)} 保险箱规则`,
    description: form.description.trim(),
    enabled: form.enabled,
    targetType: 'ATTACHMENT',
    pathPatterns,
    password,
    priority: Number(form.priority) || 0,
    ttlSeconds: Number(form.ttlSeconds) || ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS,
  }
}

function parsePermalinkPathname(permalink: string, baseOrigin: string) {
  try {
    return new URL(permalink, baseOrigin).pathname
  } catch {
    return permalink
  }
}

function defaultBaseOrigin() {
  if (typeof window !== 'undefined' && window.location?.origin) {
    return window.location.origin
  }
  return 'http://localhost'
}

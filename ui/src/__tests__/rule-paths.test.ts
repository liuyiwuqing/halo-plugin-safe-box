import { describe, expect, it } from 'vitest'
import type { Attachment } from '@halo-dev/api-client'
import type { SafeBoxRule } from '../api'
import {
  buildRouteRuleMatches,
  normalizeRoutePattern,
  normalizeResourcePath,
} from '../views/console/route-tree'
import {
  buildAttachmentSafeBoxRuleRequest,
  buildAttachmentSafeBoxRuleRequestFromForm,
  createDefaultAttachmentSafeBoxRuleForm,
  getAttachmentProtectionCapability,
} from '../extension-points/attachment-safe-box-rule-core'

const attachment = (permalink: string) =>
  ({
    metadata: { name: 'report' },
    status: { permalink },
  }) as Attachment

const rule = (pattern: string): SafeBoxRule => ({
  apiVersion: 'safebox.muyin.site/v1alpha1',
  kind: 'SafeBoxRule',
  metadata: { name: 'test-rule' },
  spec: { displayName: 'Test rule', targetType: 'ROUTE', pathPatterns: [pattern], enabled: true },
})

describe('rule pattern and resource path normalization', () => {
  it('preserves question-mark wildcards in rule patterns', () => {
    expect(normalizeRoutePattern(' /reports//report-?.pdf/ ')).toBe('/reports/report-?.pdf')
  })

  it('extracts a concrete URL path without its query or fragment', () => {
    expect(normalizeResourcePath('https://example.com/reports/a.pdf?download=1#page=2')).toBe(
      '/reports/a.pdf',
    )
  })

  it('matches compound wildcards before a trailing directory wildcard', () => {
    expect(
      buildRouteRuleMatches([rule('/reports/*/202?/**')], '/reports/team/2026/a.pdf'),
    ).toHaveLength(1)
    expect(buildRouteRuleMatches([rule('/reports/*/202?/**')], '/reports/team/2026')).toHaveLength(
      1,
    )
    expect(
      buildRouteRuleMatches([rule('/reports/*/202?/**')], '/reports/team/2030/a.pdf'),
    ).toHaveLength(0)
  })

  it('matches a single-character wildcard without changing its meaning', () => {
    expect(buildRouteRuleMatches([rule('/report-?.pdf')], '/report-a.pdf')).toHaveLength(1)
    expect(buildRouteRuleMatches([rule('/report-?.pdf')], '/report-aa.pdf')).toHaveLength(0)
  })
})

describe('attachment protection capability', () => {
  const origin = 'https://blog.example.com'

  it('accepts only same-origin upload paths and makes the deployment limit explicit', () => {
    expect(
      getAttachmentProtectionCapability('/upload/report.pdf?download=1', origin),
    ).toMatchObject({
      supported: true,
      path: '/upload/report.pdf',
      reason: expect.stringContaining('Halo'),
    })
    expect(getAttachmentProtectionCapability(`${origin}/upload/report.pdf`, origin).supported).toBe(
      true,
    )
  })

  it.each([
    ['https://cdn.example.com/upload/report.pdf', '外部'],
    ['//cdn.example.com/upload/report.pdf', '外部'],
    ['/uploads/report.pdf', '/upload'],
    ['javascript:alert(1)', 'HTTP'],
    ['', '地址'],
  ])('rejects unsupported address %s with an explanation', (url, reason) => {
    expect(getAttachmentProtectionCapability(url, origin)).toMatchObject({
      supported: false,
      reason: expect.stringContaining(reason),
    })
  })

  it('does not build a rule for an external attachment even when its pathname is /upload', () => {
    expect(
      buildAttachmentSafeBoxRuleRequest(
        attachment('https://cdn.example.com/upload/report.pdf'),
        'secret',
        origin,
      ),
    ).toBeNull()
    expect(
      buildAttachmentSafeBoxRuleRequest(
        attachment(`${origin}/upload/report.pdf`),
        'secret',
        origin,
      ),
    ).toMatchObject({ targetType: 'ATTACHMENT', pathPatterns: ['/upload/report.pdf'] })
  })

  it('leaves a new rule TTL to the global default and preserves an explicit TTL', () => {
    const file = attachment('/upload/report.pdf')
    const form = createDefaultAttachmentSafeBoxRuleForm(file)
    expect(form.ttlSeconds).toBe(0)
    form.password = 'secret'
    expect(buildAttachmentSafeBoxRuleRequestFromForm(file, form)?.ttlSeconds).toBeUndefined()
    form.ttlSeconds = 300
    expect(buildAttachmentSafeBoxRuleRequestFromForm(file, form)?.ttlSeconds).toBe(300)
  })
})

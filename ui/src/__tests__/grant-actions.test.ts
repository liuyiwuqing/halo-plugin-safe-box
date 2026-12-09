// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import SafeBoxRuleAccessActions from '../views/console/SafeBoxRuleAccessActions.vue'

const api = vi.hoisted(() => ({
  createGrant: vi.fn(),
  deleteGrant: vi.fn(),
  listGrants: vi.fn(),
  revokeGrant: vi.fn(),
  revokeRuleAccess: vi.fn(),
}))
const dialogs = vi.hoisted(() => ({ warning: vi.fn() }))
vi.mock('../api/grants', () => api)
vi.mock('@halo-dev/components', () => ({
  Dialog: dialogs,
  Toast: { success: vi.fn(), warning: vi.fn(), error: vi.fn() },
  VButton: { template: '<button><slot /></button>' },
  VModal: {
    props: ['visible'],
    template: '<section v-if="visible" data-modal><slot /><slot name="footer" /></section>',
  },
}))

const rule = {
  apiVersion: 'safebox.muyin.site/v1alpha1',
  kind: 'SafeBoxRule',
  metadata: { name: 'rule-1' },
  spec: {
    displayName: 'Private documents',
    enabled: true,
    pathPatterns: ['/upload/report.pdf'],
    accessVersion: 'v1',
  },
}
const grant = {
  apiVersion: 'safebox.muyin.site/v1alpha1',
  kind: 'SafeBoxGrant',
  metadata: { name: 'grant-1' },
  spec: {
    ruleName: 'rule-1',
    path: '/upload/report.pdf',
    type: 'SHARE',
    expiresAt: '2099-01-01T00:00:00Z',
    accessVersion: 'v1',
  },
}
const wrappers: VueWrapper[] = []
const button = (wrapper: VueWrapper, text: string) =>
  wrapper.findAll('button').find((item) => item.text() === text)!
async function open() {
  const wrapper = mount(SafeBoxRuleAccessActions, {
    props: { rule },
    global: { directives: { permission: {} } },
  })
  wrappers.push(wrapper)
  await button(wrapper, '分享与授权').trigger('click')
  await flushPromises()
  return wrapper
}

describe('share and access-code management', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    api.listGrants.mockResolvedValue({ items: [grant], totalPages: 1 })
    api.createGrant.mockResolvedValue({
      grant,
      credential: 'one-time-secret',
      sharePath: '/safebox/share/grant-1#one-time-secret',
    })
    api.revokeGrant.mockResolvedValue({ ...grant, spec: { ...grant.spec, revoked: true } })
    api.revokeRuleAccess.mockResolvedValue({ ...rule, spec: { ...rule.spec, accessVersion: 'v2' } })
  })
  afterEach(() => {
    wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it('keeps the one-time credential visible after creation, then removes it permanently on close', async () => {
    const wrapper = await open()
    await button(wrapper, '创建授权').trigger('click')
    await flushPromises()
    expect(
      (wrapper.find('textarea[aria-label="新建授权凭据"]').element as HTMLTextAreaElement).value,
    ).toContain('one-time-secret')
    expect(wrapper.emitted('changed')).toBeUndefined()
    await button(wrapper, '关闭').trigger('click')
    await button(wrapper, '分享与授权').trigger('click')
    await flushPromises()
    expect(wrapper.find('textarea[aria-label="新建授权凭据"]').exists()).toBe(false)
    expect(api.createGrant).toHaveBeenCalledTimes(1)
    expect(wrapper.html()).not.toContain('one-time-secret')
  })

  it('creates an independent access code with the selected expiry and exact path scope', async () => {
    api.createGrant.mockResolvedValue({
      grant: { ...grant, spec: { ...grant.spec, type: 'CODE' } },
      credential: 'one-time-code',
    })
    const wrapper = await open()
    await wrapper.find('select[aria-label="授权方式"]').setValue('CODE')
    await wrapper.find('select[aria-label="有效期"]').setValue('1')
    const startedAt = Date.now()
    await button(wrapper, '创建授权').trigger('click')
    await flushPromises()
    expect(api.createGrant).toHaveBeenCalledWith(
      expect.objectContaining({
        ruleName: 'rule-1',
        path: '/upload/report.pdf',
        type: 'CODE',
        includeChildren: false,
      }),
    )
    const expiresAt = Date.parse(api.createGrant.mock.calls[0]![0].expiresAt)
    expect(expiresAt - startedAt).toBeGreaterThanOrEqual(3600000)
    expect(expiresAt - startedAt).toBeLessThan(3605000)
    expect(
      (wrapper.find('textarea[aria-label="新建授权凭据"]').element as HTMLTextAreaElement).value,
    ).toBe('one-time-code')
  })

  it('revokes only the selected grant after confirmation and keeps the list open', async () => {
    const wrapper = await open()
    await button(wrapper, '撤销').trigger('click')
    expect(api.revokeGrant).not.toHaveBeenCalled()
    api.listGrants.mockResolvedValue({
      items: [{ ...grant, spec: { ...grant.spec, revoked: true } }],
      totalPages: 1,
    })
    await dialogs.warning.mock.calls[0]![0].onConfirm()
    await flushPromises()
    expect(api.revokeGrant).toHaveBeenCalledWith('grant-1')
    expect(wrapper.text()).toContain('已撤销')
    expect(wrapper.find('[data-modal]').exists()).toBe(true)
    expect(wrapper.emitted('changed')).toBeUndefined()
  })

  it('deletes a revoked grant after confirmation and keeps the list open', async () => {
    api.listGrants.mockResolvedValue({
      items: [{ ...grant, spec: { ...grant.spec, revoked: true } }],
      totalPages: 1,
    })
    const wrapper = await open()
    await button(wrapper, '删除').trigger('click')
    expect(api.deleteGrant).not.toHaveBeenCalled()
    api.listGrants.mockResolvedValue({
      items: [
        {
          ...grant,
          metadata: { ...grant.metadata, deletionTimestamp: '2026-01-01T00:00:00Z' },
          spec: { ...grant.spec, revoked: true },
        },
      ],
      totalPages: 1,
    })
    await dialogs.warning.mock.calls[0]![0].onConfirm()
    await flushPromises()
    expect(api.deleteGrant).toHaveBeenCalledWith('grant-1')
    expect(wrapper.text()).toContain('暂无分享或访问码授权')
    expect(wrapper.find('[data-modal]').exists()).toBe(true)
  })

  it('hides grants that Halo has marked as deleting', async () => {
    api.listGrants.mockResolvedValue({
      items: [
        {
          ...grant,
          metadata: { ...grant.metadata, deletionTimestamp: '2026-01-01T00:00:00Z' },
        },
      ],
      totalPages: 1,
    })
    const wrapper = await open()
    expect(wrapper.text()).toContain('暂无分享或访问码授权')
    expect(wrapper.text()).not.toContain('/upload/report.pdf')
  })

  it('loads the requested page and can return to the previous page', async () => {
    api.listGrants.mockResolvedValue({ items: [grant], totalPages: 2 })
    const wrapper = await open()
    await button(wrapper, '下一页').trigger('click')
    await flushPromises()
    expect(api.listGrants).toHaveBeenLastCalledWith('rule-1', 2)
    expect(wrapper.text()).toContain('2 / 2')
    expect(button(wrapper, '下一页').attributes('disabled')).toBeDefined()
    await button(wrapper, '上一页').trigger('click')
    await flushPromises()
    expect(api.listGrants).toHaveBeenLastCalledWith('rule-1', 1)
  })

  it('closes and refreshes rule state after confirming revocation of every authorization', async () => {
    const wrapper = await open()
    await button(wrapper, '撤销全部已有授权').trigger('click')
    expect(api.revokeRuleAccess).not.toHaveBeenCalled()
    await dialogs.warning.mock.calls[0]![0].onConfirm()
    await flushPromises()
    expect(api.revokeRuleAccess).toHaveBeenCalledWith('rule-1')
    expect(wrapper.emitted('changed')).toHaveLength(1)
    expect(wrapper.find('[data-modal]').exists()).toBe(false)
  })

  it('shows a retryable load error rather than an empty authorization history', async () => {
    api.listGrants.mockRejectedValueOnce(new Error('offline'))
    const wrapper = await open()
    expect(wrapper.text()).toContain('加载授权失败')
    expect(wrapper.text()).not.toContain('暂无分享或访问码授权')
    await button(wrapper, '重试').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('分享链接 · 有效')
  })

  it('keeps the dialog open during creation so the returned credential cannot be lost', async () => {
    let finish!: (value: unknown) => void
    api.createGrant.mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve
      }),
    )
    const wrapper = await open()
    await button(wrapper, '创建授权').trigger('click')
    expect(button(wrapper, '关闭').attributes('disabled')).toBeDefined()
    await button(wrapper, '关闭').trigger('click')
    expect(wrapper.find('[data-modal]').exists()).toBe(true)
    finish({ grant, credential: 'delayed-secret' })
    await flushPromises()
    expect(
      (wrapper.find('textarea[aria-label="新建授权凭据"]').element as HTMLTextAreaElement).value,
    ).toBe('delayed-secret')
  })

  it('does not show a stale list response from a previous modal session', async () => {
    let finish!: (value: unknown) => void
    api.listGrants.mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve
      }),
    )
    const wrapper = await open()
    await button(wrapper, '关闭').trigger('click')
    await button(wrapper, '分享与授权').trigger('click')
    await flushPromises()
    finish({
      items: [{ ...grant, spec: { ...grant.spec, path: '/stale-response' } }],
      totalPages: 9,
    })
    await flushPromises()
    expect(wrapper.text()).not.toContain('/stale-response')
    expect(wrapper.text()).toContain('/upload/report.pdf')
  })
})

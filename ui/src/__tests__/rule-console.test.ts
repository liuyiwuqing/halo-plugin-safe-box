// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import SafeBoxRuleConsole from '../views/console/SafeBoxRuleConsole.vue'
import AttachmentSafeBoxRuleModal from '../extension-points/AttachmentSafeBoxRuleModal.vue'

const api = vi.hoisted(() => ({
  listSafeBoxRules: vi.fn(),
  previewSafeBoxRuleMatch: vi.fn(),
  createSafeBoxRule: vi.fn(),
  updateSafeBoxRule: vi.fn(),
  deleteSafeBoxRule: vi.fn(),
  fetchUrlPwdEnabled: vi.fn(),
  createSafeBoxUrlPwd: vi.fn(),
}))
vi.mock('../api', () => api)
vi.mock('../views/console/SafeBoxRuleAccessActions.vue', () => ({
  default: { template: '<span />' },
}))
vi.mock('@halo-dev/components', () => {
  const container = { template: '<div><slot /><slot name="actions" /></div>' }
  const icon = { template: '<span />' }
  return {
    Dialog: { warning: vi.fn() },
    Toast: { warning: vi.fn(), error: vi.fn(), success: vi.fn() },
    VButton: { template: '<button><slot /></button>' },
    VCard: container,
    VEmpty: container,
    VLoading: icon,
    VModal: {
      props: ['visible'],
      template: '<section v-if="visible" data-modal><slot /><slot name="footer" /></section>',
    },
    VPagination: icon,
    VStatusDot: { props: ['text'], template: '<span>{{ text }}</span>' },
    VSwitch: icon,
    IconAddCircle: icon,
    IconDeleteBin: icon,
    IconEye: icon,
    IconEyeOff: icon,
    IconFolder: icon,
    IconLink: icon,
    IconLockPasswordLine: icon,
    IconRefreshLine: icon,
    IconRiPencilFill: icon,
    IconSearch: icon,
  }
})

const attachmentRule = {
  apiVersion: 'safebox.muyin.site/v1alpha1',
  kind: 'SafeBoxRule',
  metadata: { name: 'attachment-rule' },
  spec: {
    displayName: 'Attachment rule',
    targetType: 'ATTACHMENT',
    enabled: true,
    pathPatterns: ['/upload/report.pdf'],
    ttlSeconds: 300,
  },
}
const wrappers: VueWrapper[] = []
const global = { directives: { permission: {} } }
const button = (wrapper: VueWrapper, text: string) =>
  wrapper.findAll('button').find((item) => item.text() === text)!

describe('rule management interactions', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    window.history.replaceState({}, '', '/')
    api.listSafeBoxRules.mockResolvedValue({ items: [], total: 0, page: 1, size: 500 })
    api.previewSafeBoxRuleMatch.mockResolvedValue({ matched: false, matches: [] })
    api.createSafeBoxRule.mockResolvedValue(attachmentRule)
    api.fetchUrlPwdEnabled.mockResolvedValue(false)
  })
  afterEach(() => {
    wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it('shows the backend winner even when a different object type is absent from the list', async () => {
    api.listSafeBoxRules.mockResolvedValue({
      items: [attachmentRule],
      total: 1,
      page: 1,
      size: 500,
    })
    api.previewSafeBoxRuleMatch.mockResolvedValue({
      matches: [
        {
          ruleName: 'site-rule',
          displayName: 'Private site',
          targetType: 'SITE',
          finalHit: true,
          rank: 1,
          matchedPattern: '/**',
        },
        {
          ruleName: 'attachment-rule',
          displayName: 'Attachment rule',
          targetType: 'ATTACHMENT',
          finalHit: false,
          rank: 2,
          matchedPattern: '/upload/report.pdf',
        },
      ],
    })
    const wrapper = mount(SafeBoxRuleConsole, { global })
    wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.text()).toContain('最终匹配：Private site')
    expect(wrapper.text()).toContain('命中顺位 #2')
    expect(api.previewSafeBoxRuleMatch.mock.calls.every((call) => call.length === 1)).toBe(true)
    await wrapper.find('.safe-box-toolbar select:last-of-type').setValue('ATTACHMENT')
    await flushPromises()
    expect(wrapper.text()).toContain('最终匹配：Private site')
  })

  it('creates a rule without truncating a wildcard and leaves the TTL to plugin settings', async () => {
    const wrapper = mount(SafeBoxRuleConsole, { global })
    wrappers.push(wrapper)
    await flushPromises()
    await button(wrapper, '新建规则').trigger('click')
    const modal = wrapper.find('[data-modal]')
    await modal.find('input[placeholder="例如：私密页面"]').setValue('Reports')
    await modal.find('select').setValue('ROUTE')
    await modal.find('textarea').setValue('/report-?.pdf')
    const password = modal.find('input[autocomplete="new-password"]')
    expect(password.attributes('type')).toBe('password')
    await password.setValue('secret')
    await button(wrapper, '创建规则').trigger('click')
    await flushPromises()
    expect(api.createSafeBoxRule).toHaveBeenCalledWith(
      expect.objectContaining({ pathPatterns: ['/report-?.pdf'], ttlSeconds: undefined }),
    )
  })

  it('opens a requested existing rule for editing without exposing its password', async () => {
    window.history.replaceState({}, '', '/?edit=attachment-rule&keyword=Attachment')
    api.listSafeBoxRules.mockResolvedValue({
      items: [attachmentRule],
      total: 1,
      page: 1,
      size: 500,
    })
    const wrapper = mount(SafeBoxRuleConsole, { global })
    wrappers.push(wrapper)
    await flushPromises()
    const modal = wrapper.find('[data-modal]')
    expect(modal.exists()).toBe(true)
    expect(
      (modal.find('input[placeholder="例如：私密页面"]').element as HTMLInputElement).value,
    ).toBe('Attachment rule')
    expect(modal.find('input[autocomplete="new-password"]').attributes('type')).toBe('password')
    expect(api.listSafeBoxRules).toHaveBeenCalledWith(
      expect.objectContaining({ keyword: 'Attachment' }),
    )
  })

  it('shows the permanent link button only when URL password mode is enabled', async () => {
    api.listSafeBoxRules.mockResolvedValue({
      items: [attachmentRule],
      total: 1,
      page: 1,
      size: 500,
    })
    const wrapper = mount(SafeBoxRuleConsole, { global })
    wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.text()).not.toContain('获取免密链接')

    api.fetchUrlPwdEnabled.mockResolvedValue(true)
    const enabledWrapper = mount(SafeBoxRuleConsole, { global })
    wrappers.push(enabledWrapper)
    await flushPromises()
    expect(enabledWrapper.text()).toContain('获取免密链接')
  })

  it('refuses creation for an external attachment and explains why', async () => {
    const wrapper = mount(AttachmentSafeBoxRuleModal, {
      global,
      props: {
        attachment: {
          metadata: { name: 'external' },
          status: { permalink: 'https://cdn.example.com/upload/file.pdf' },
        } as never,
      },
    })
    wrappers.push(wrapper)
    await flushPromises()
    expect(wrapper.text()).toContain('外部附件地址')
    expect(button(wrapper, '创建规则').attributes('disabled')).toBeDefined()
    expect(api.previewSafeBoxRuleMatch).not.toHaveBeenCalled()
    expect(api.createSafeBoxRule).not.toHaveBeenCalled()
  })
})

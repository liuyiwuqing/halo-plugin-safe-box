// @vitest-environment jsdom

import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Attachment } from '@halo-dev/api-client'
import { nextTick } from 'vue'
import { openAttachmentSafeBoxRuleModal } from '../attachment-safe-box-rule-modal'
import { createSafeBoxRule, previewSafeBoxRuleMatch } from '../../api'

vi.mock('../../api', () => ({
  createSafeBoxRule: vi.fn(),
  previewSafeBoxRuleMatch: vi.fn(),
}))

vi.mock('@halo-dev/components', async () => {
  const vue = await import('vue')

  return {
    IconLockPasswordLine: vue.defineComponent({
      name: 'IconLockPasswordLine',
      setup: () => () => vue.h('svg'),
    }),
    Toast: {
      error: vi.fn(),
      success: vi.fn(),
      warning: vi.fn(),
    },
    VButton: vue.defineComponent({
      name: 'VButton',
      props: {
        disabled: {
          default: false,
          type: Boolean,
        },
        loading: {
          default: false,
          type: Boolean,
        },
      },
      setup:
        (props, { slots }) =>
        () =>
          vue.h(
            'button',
            {
              disabled: props.disabled,
            },
            [slots.default?.(), props.loading ? '加载中' : ''],
          ),
    }),
    VLoading: vue.defineComponent({
      name: 'VLoading',
      setup: () => () => vue.h('span', '加载中'),
    }),
    VModal: vue.defineComponent({
      name: 'VModal',
      props: {
        visible: {
          default: undefined,
          type: Boolean,
        },
        title: {
          default: undefined,
          type: String,
        },
      },
      emits: ['close', 'update:visible'],
      setup: (props, { slots }) => {
        const shown = vue.ref(false)

        vue.watch(
          () => props.visible,
          (value) => {
            shown.value = value === true
          },
        )
        vue.onMounted(() => {
          if (props.visible === undefined) {
            shown.value = true
          }
        })

        return () =>
          vue.h(
            'div',
            {
              class: 'modal-wrapper',
              style: {
                display: shown.value ? '' : 'none',
              },
            },
            [vue.h('h2', props.title), slots.default?.(), slots.actions?.(), slots.footer?.()],
          )
      },
    }),
    VStatusDot: vue.defineComponent({
      name: 'VStatusDot',
      props: {
        text: {
          default: '',
          type: String,
        },
      },
      setup: (props) => () => vue.h('span', props.text),
    }),
  }
})

describe('openAttachmentSafeBoxRuleModal integration', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.mocked(createSafeBoxRule).mockReset()
    vi.mocked(previewSafeBoxRuleMatch).mockReset()
  })

  it('opens the real modal when mounted programmatically', async () => {
    vi.mocked(previewSafeBoxRuleMatch).mockResolvedValue({
      matched: false,
      normalizedPath: '/upload/contract.pdf',
      matches: [],
    })

    openAttachmentSafeBoxRuleModal(
      attachment({
        displayName: '合同.pdf',
        permalink: '/upload/contract.pdf',
      }),
    )

    await nextTick()
    await nextTick()

    const modalWrapper = document.body.querySelector<HTMLElement>('.modal-wrapper')
    expect(modalWrapper).not.toBeNull()
    expect(modalWrapper?.style.display).not.toBe('none')
  })

  it('keeps submit enabled when only parent rules hit the attachment path', async () => {
    vi.mocked(previewSafeBoxRuleMatch).mockResolvedValue({
      input: '/upload/private/reports/2026.pdf',
      matched: true,
      normalizedPath: '/upload/private/reports/2026.pdf',
      matches: [
        {
          rank: 1,
          finalHit: true,
          ruleName: 'safebox-rule-private',
          displayName: '私密附件规则',
          matchedPattern: '/upload/private/**',
          sourcePath: '/upload/private',
          priority: 50,
          specificity: 2013,
        },
        {
          rank: 2,
          finalHit: false,
          ruleName: 'safebox-rule-reports',
          displayName: '报表目录规则',
          matchedPattern: '/upload/private/reports',
          sourcePath: '/upload/private/reports',
          priority: 10,
          specificity: 3020,
        },
      ],
    })

    openAttachmentSafeBoxRuleModal(
      attachment({
        displayName: '年度报告.pdf',
        permalink: 'https://example.com/upload/private/reports/2026.pdf?download=1',
      }),
    )

    await nextTick()
    await nextTick()
    await nextTick()

    expect(previewSafeBoxRuleMatch).toHaveBeenCalledWith('/upload/private/reports/2026.pdf')
    expect(document.body.textContent).toContain('已有父级或通配规则命中该附件路径')
    expect(document.body.textContent).toContain('仍可创建当前附件的精确路径规则')
    expect(document.body.textContent).toContain('私密附件规则')
    expect(document.body.textContent).toContain('/upload/private')
    expect(document.body.textContent).toContain('priority')
    expect(document.body.textContent).toContain('50')
    expect(document.body.textContent).toContain('specificity')
    expect(document.body.textContent).toContain('2013')
    expect(document.body.textContent).toContain('创建规则')

    const submitButton = Array.from(document.body.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('创建规则'),
    )
    expect(submitButton?.disabled).toBe(false)
  })

  it('disables submit when an exact attachment path rule already exists', async () => {
    vi.mocked(previewSafeBoxRuleMatch).mockResolvedValue({
      input: '/upload/private/reports/2026.pdf',
      matched: true,
      normalizedPath: '/upload/private/reports/2026.pdf',
      matches: [
        {
          rank: 1,
          finalHit: true,
          ruleName: 'safebox-rule-report',
          displayName: '年度报告规则',
          matchedPattern: '/upload/private/reports/2026.pdf',
          sourcePath: '/upload/private/reports/2026.pdf',
          priority: 0,
          specificity: 4032,
        },
      ],
    })

    openAttachmentSafeBoxRuleModal(
      attachment({
        displayName: '年度报告.pdf',
        permalink: 'https://example.com/upload/private/reports/2026.pdf?download=1',
      }),
    )

    await nextTick()
    await nextTick()
    await nextTick()

    expect(document.body.textContent).toContain('已存在规则')

    const submitButton = Array.from(document.body.querySelectorAll('button')).find((button) =>
      button.textContent?.includes('已存在规则'),
    )
    expect(submitButton?.disabled).toBe(true)
  })
})

function attachment(options: { displayName: string; permalink: string }): Attachment {
  return {
    apiVersion: 'storage.halo.run/v1alpha1',
    kind: 'Attachment',
    metadata: {
      name: 'attachment-a',
    },
    spec: {
      displayName: options.displayName,
    },
    status: {
      permalink: options.permalink,
    },
  } as Attachment
}

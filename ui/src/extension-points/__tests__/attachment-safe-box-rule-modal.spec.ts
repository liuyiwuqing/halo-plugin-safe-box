// @vitest-environment jsdom

import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Attachment } from '@halo-dev/api-client'
import { createApp, defineComponent, h, nextTick } from 'vue'
import { openAttachmentSafeBoxRuleModal } from '../attachment-safe-box-rule-modal'

const { modalContextKey } = vi.hoisted(() => ({
  modalContextKey: Symbol('modalContext'),
}))

vi.mock('../AttachmentSafeBoxRuleModal.vue', async () => {
  const vue = await import('vue')
  return {
    default: vue.defineComponent({
      name: 'AttachmentSafeBoxRuleModal',
      props: {
        attachment: {
          required: true,
          type: Object,
        },
      },
      emits: ['close'],
      setup: (props) => {
        const modalContext = vue.inject(modalContextKey, '')
        return () =>
          vue.h('section', { 'data-modal-context': modalContext }, [
            vue.h('h2', '新增保险箱规则'),
            vue.h('p', (props.attachment as Attachment).spec?.displayName),
          ])
      },
    }),
  }
})

describe('openAttachmentSafeBoxRuleModal', () => {
  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('mounts the modal with the host app context', async () => {
    const app = createApp(
      defineComponent({
        setup: () => () => h('div'),
      }),
    )
    app.provide(modalContextKey, 'halo-console-context')

    openAttachmentSafeBoxRuleModal(
      attachment({
        displayName: '合同.pdf',
        permalink: '/upload/contract.pdf',
      }),
      app._context,
    )
    await nextTick()

    const modal = document.body.querySelector('[data-modal-context]')
    expect(modal?.getAttribute('data-modal-context')).toBe('halo-console-context')
    expect(document.body.textContent).toContain('新增保险箱规则')
    expect(document.body.textContent).toContain('合同.pdf')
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

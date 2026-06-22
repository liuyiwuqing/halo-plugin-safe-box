import { describe, expect, it } from 'vitest'
import type { Attachment } from '@halo-dev/api-client'
import { ref } from 'vue'
import {
  ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS,
  buildAttachmentSafeBoxRuleRequest,
  createAttachmentSafeBoxRuleOperationItems,
  createDefaultAttachmentSafeBoxRuleForm,
  resolveAttachmentRulePath,
} from '../attachment-safe-box-rule'
import { buildAttachmentSafeBoxRuleRequestFromForm } from '../attachment-safe-box-rule-core'

describe('attachment-safe-box-rule', () => {
  it('builds a create request from an attachment permalink', () => {
    const request = buildAttachmentSafeBoxRuleRequest(
      attachment({
        displayName: '财务报表.pdf',
        permalink: 'https://example.com/upload/report/finance.pdf?download=1',
      }),
      'secret',
      'https://example.com',
    )

    expect(request).toEqual({
      displayName: '财务报表.pdf 保险箱规则',
      description: '由附件列表为「财务报表.pdf」创建',
      enabled: true,
      pathPatterns: ['/upload/report/finance.pdf'],
      password: 'secret',
      priority: 0,
      ttlSeconds: ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS,
    })
  })

  it('normalizes relative permalinks as attachment rule paths', () => {
    expect(resolveAttachmentRulePath('/upload//private/image.png#preview')).toBe(
      '/upload/private/image.png',
    )
  })

  it('does not build a request without permalink or password', () => {
    expect(
      buildAttachmentSafeBoxRuleRequest(
        attachment({
          displayName: '无地址附件',
          permalink: '',
        }),
        'secret',
      ),
    ).toBeNull()

    expect(
      buildAttachmentSafeBoxRuleRequest(
        attachment({
          displayName: '无密码附件',
          permalink: '/upload/private/image.png',
        }),
        '  ',
      ),
    ).toBeNull()
  })

  it('uses the attachment permalink path instead of editable form text', () => {
    const currentAttachment = attachment({
      displayName: '合同.pdf',
      permalink: '/upload/private/contract.pdf',
    })
    const form = createDefaultAttachmentSafeBoxRuleForm(currentAttachment)
    form.pathPatternsText = '/upload/other.pdf'
    form.password = 'secret'

    const request = buildAttachmentSafeBoxRuleRequestFromForm(currentAttachment, form)

    expect(request?.pathPatterns).toEqual(['/upload/private/contract.pdf'])
  })

  it('creates an async attachment operation component with the original attachment ref', () => {
    const attachmentRef = ref(
      attachment({
        displayName: '合同.pdf',
        permalink: '/upload/contract.pdf',
      }),
    )
    const [operation] = createAttachmentSafeBoxRuleOperationItems(attachmentRef)

    expect(operation).toMatchObject({
      priority: 20,
      label: '新增保险箱规则',
      hidden: false,
      permissions: ['plugin:safebox:rule:manage'],
      props: {
        attachment: attachmentRef,
      },
    })
    expect(operation.component).toEqual(expect.any(Object))
    expect(operation.action).toBeUndefined()
  })

  it('keeps the operation visible because disabled state belongs to the operation component', () => {
    const [operation] = createAttachmentSafeBoxRuleOperationItems(
      ref(
        attachment({
          displayName: '待处理附件',
          permalink: '',
        }),
      ),
    )

    expect(operation.hidden).toBe(false)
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

import type { Attachment } from '@halo-dev/api-client'
import type { OperationItem } from '@halo-dev/ui-shared'
import { defineAsyncComponent, type Ref } from 'vue'
import {
  ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION,
  buildAttachmentSafeBoxRuleRequest,
} from './attachment-safe-box-rule-core'

export {
  ATTACHMENT_SAFE_BOX_RULE_DEFAULT_TTL_SECONDS,
  attachmentSafeBoxAccessMethods,
  buildAttachmentSafeBoxRuleRequest,
  createDefaultAttachmentSafeBoxRuleForm,
  resolveAttachmentRulePath,
} from './attachment-safe-box-rule-core'

export function createAttachmentSafeBoxRuleOperationItems(
  attachment: Ref<Attachment>,
): OperationItem<Attachment>[] {
  return [
    {
      priority: 20,
      component: defineAsyncComponent(() => import('./AttachmentSafeBoxRuleOperation.vue')),
      props: {
        attachment,
      },
      label: '新增保险箱规则',
      hidden: false,
      permissions: [ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION],
    },
  ]
}

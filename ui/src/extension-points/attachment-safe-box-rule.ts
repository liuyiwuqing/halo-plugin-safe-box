import type { Attachment } from '@halo-dev/api-client'
import type { OperationItem } from '@halo-dev/ui-shared'
import type { Ref } from 'vue'
import AttachmentSafeBoxRuleOperation from './AttachmentSafeBoxRuleOperation.vue'
import { ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION } from './attachment-safe-box-rule-core'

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
      component: AttachmentSafeBoxRuleOperation,
      props: {
        attachment,
      },
      label: '新增保险箱规则',
      hidden: false,
      permissions: [ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION],
    },
  ]
}

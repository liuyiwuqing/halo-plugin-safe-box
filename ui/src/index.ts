import { definePlugin } from '@halo-dev/ui-shared'
import { IconLockPasswordLine } from '@halo-dev/components'
import { createInput } from '@formkit/vue'
import { markRaw } from 'vue'
import SafeBoxRuleConsole from './views/console/SafeBoxRuleConsole.vue'
import SignatureKeyInput from './formkit/SignatureKeyInput.vue'
import { createAttachmentSafeBoxRuleOperationItems } from './extension-points/attachment-safe-box-rule'

export default definePlugin({
  formkit: {
    inputs: {
      safeboxSignatureKey: createInput(SignatureKeyInput, { type: 'input' }),
    },
  },
  components: {},
  routes: [
    {
      parentName: 'Root',
      route: {
        path: '/safe-box',
        name: 'SafeBoxRules',
        component: SafeBoxRuleConsole,
        meta: {
          title: '保险箱',
          searchable: true,
          permissions: ['plugin:safebox:rule:view'],
          menu: {
            name: '保险箱',
            group: 'tool',
            icon: markRaw(IconLockPasswordLine),
            priority: 40,
          },
        },
      },
    },
  ],
  extensionPoints: {
    'attachment:list-item:operation:create': createAttachmentSafeBoxRuleOperationItems,
  },
})

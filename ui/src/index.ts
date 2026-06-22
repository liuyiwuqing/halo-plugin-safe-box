import { definePlugin } from '@halo-dev/ui-shared'
import { IconLockPasswordLine } from '@halo-dev/components'
import {defineAsyncComponent, markRaw, type Ref} from 'vue'
import SafeBoxRuleConsole from './views/console/SafeBoxRuleConsole.vue'
import {ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION} from "@/extension-points/attachment-safe-box-rule-core.ts";

export default definePlugin({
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
    "attachment:list-item:operation:create": (attachment: Ref) => {
      return [
        {
          priority: 20,
          component: defineAsyncComponent(() => import("./extension-points/AttachmentSafeBoxRuleOperation.vue")),
          permissions: [ATTACHMENT_SAFE_BOX_RULE_MANAGE_PERMISSION],
          props: {
            attachment: attachment,
          },
          hidden: false,
        },
      ];
    },
  },
})

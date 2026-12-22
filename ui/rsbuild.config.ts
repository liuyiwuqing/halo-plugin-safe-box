import { rsbuildConfig } from '@halo-dev/ui-plugin-bundler-kit/rsbuild'
import Icons from 'unplugin-icons/rspack'
import { pluginSass } from '@rsbuild/plugin-sass'
import type { RsbuildConfig } from '@rsbuild/core'

const PLUGIN_ID = 'PluginSafeBox'
const PLUGIN_LAYER = `halo-plugins.${PLUGIN_ID}`

// 该项目未直接依赖 postcss，这里只用最小的结构类型描述用到的 API。
type CssNode = { type: string; name?: string; params?: string; toString: () => string }
type CssRule = {
  parent?: { type: string; name?: string }
  selectors: string[]
  remove: () => void
}
type CssRoot = {
  first?: CssNode
  nodes?: CssNode[]
  walkAtRules: (name: string, cb: (rule: CssNode) => void) => void
  walkDecls: (prop: RegExp, cb: (decl: { value: string }) => void) => void
  walkRules: (cb: (rule: CssRule) => void) => void
  removeAll: () => void
  append: (css: string) => void
}

// 宿主 base 层已经提供全局重置，插件不再声明这些选择器上的规则。
const isGlobalSelector = (selector: string) => {
  const value = selector.trim()
  return (
    value === '*' ||
    value === ':root' ||
    value === 'html' ||
    value === 'body' ||
    value.startsWith('*::')
  )
}

/**
 * 将插件样式收敛到 halo-plugins.PluginSafeBox 层：
 * - 移除会改变宿主的 :root/html/body/* 规则
 * - @keyframes 名称加插件前缀，并同步改写 animation 引用
 * - 其余规则整体包进插件专属层
 */
const pluginIsolation = {
  postcssPlugin: 'halo-plugin-isolation',
  Once(root: CssRoot) {
    const keyframeNames = new Set<string>()
    root.walkAtRules('keyframes', (rule) => {
      const name = (rule.params || '').trim()
      keyframeNames.add(name)
      rule.params = `${PLUGIN_ID}-${name}`
    })
    if (keyframeNames.size) {
      root.walkDecls(/^(animation|animation-name)$/, (decl) => {
        for (const name of keyframeNames) {
          decl.value = decl.value.replace(
            new RegExp(`(^|[\\s,])${name}(?=[\\s,]|$)`, 'g'),
            `$1${PLUGIN_ID}-${name}`,
          )
        }
      })
    }
  },
  OnceExit(root: CssRoot) {
    if (
      root.first?.type === 'atrule' &&
      root.first.name === 'layer' &&
      root.first.params === PLUGIN_LAYER
    ) {
      return
    }
    root.walkRules((rule) => {
      if (rule.parent?.type === 'atrule' && rule.parent.name?.endsWith('keyframes')) {
        return
      }
      const selectors = rule.selectors.filter((selector) => !isGlobalSelector(selector))
      if (selectors.length === 0) {
        rule.remove()
        return
      }
      rule.selectors = selectors
    })
    if (!root.nodes?.length) {
      return
    }
    // 不引入 postcss 依赖：直接以字符串形式追加，postcss 会重新解析。
    const inner = root.nodes.map((node) => node.toString()).join('\n')
    root.removeAll()
    root.append(`@layer ${PLUGIN_LAYER}{${inner}}`)
  },
}

// Halo 2.28 起前端产物走 ESM：requires >= 2.26 时 bundler-kit 会自动选择 ESM，
// 并额外产出 ui-plugin.json（入口脚本 + 单一入口样式表），资源需放到 resources/main/ui。
export default rsbuildConfig({
  manifestPath: '../src/main/resources/plugin.yaml',
  format: 'esm',
  targetHaloVersion: '2.28.0',
  rsbuild: {
    resolve: {
      alias: {
        "@": "./src",
      },
    },
    plugins: [pluginSass()],
    tools: {
      rspack: {
        plugins: [Icons({ compiler: "vue3" })],
      },
      postcss: {
        postcssOptions: {
          plugins: [pluginIsolation],
        },
      },
    },
  },
}) as RsbuildConfig

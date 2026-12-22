import { fileURLToPath, URL } from 'node:url'
import { viteConfig } from '@halo-dev/ui-plugin-bundler-kit/vite'

const config: unknown = viteConfig({
  vite: {
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
  },
})

export default config

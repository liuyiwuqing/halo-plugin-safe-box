# safe-box

safe-box - Halo 插件

## 简介

这是一个基于 Halo 的插件项目。

## 开发环境

- Java 21+
- Node.js 18+
- pnpm

## 开发

```bash
# 启用插件
./gradlew haloServer
# 开发前端
cd ui
pnpm install
pnpm dev
```

## 主题适配

受保护附件会统一跳转到固定解锁页：

```text
/safebox/unlock?path=/upload/example.png
```

主题可以提供 `safebox-unlock.html` 覆盖插件默认解锁页；未提供时使用插件内置模板。模板表单固定提交到：

```text
/apis/public.safebox.muyin.site/v1alpha1/unlock
```

可用模板变量：

- `displayName`：匹配规则名称。
- `description`：匹配规则说明或默认提示。
- `path`：待解锁附件路径。
- `error`：错误文案，密码错误时为 `密码不正确。`。
- `unlockAction`：解锁表单提交地址。
- `unlockPagePath`：固定解锁页路径。
- `rule`：匹配到的保险箱规则对象。

## 构建

```bash
./gradlew build
```

构建完成后，可以在 `build/libs` 目录找到插件 jar 文件。

## 许可证

[GPL-3.0](./LICENSE) © Lywq

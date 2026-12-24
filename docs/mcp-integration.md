# 保险箱插件接入 Halo MCP Server

保险箱插件贡献 11 个 MCP Tools：5 个查询工具、6 个写入工具，覆盖保护规则维护、路径命中预览、临时授权（分享/访问码）与撤销。协议入口、访问密钥、逐工具授权和调用记录由 Halo MCP Server 提供；插件复用现有领域服务。

- API 版本：`run.halo.mcpserver:api:1.5.0`（`compileOnly` + `testImplementation`）。
- 可选依赖：`mcp-server?: ">=1.5.0 & <2.0.0"`。
- 注册方式：`SafeBoxMcpConfiguration` 使用 `@ConditionalOnClass(name = "run.halo.mcpserver.api.McpToolProvider")`，Provider 不参与组件扫描。
- 权限：插件无独立授权开关，`permission` 回调固定放行，由 MCP Server 的访问密钥与逐工具授权控制。

## 工具清单

| 类型 | 本地名称 | 能力与边界 |
| --- | --- | --- |
| 查询 | `list_safebox_rules` | 分页查询规则，支持 `keyword`（规则名称）、`enabled`、`targetType` |
| 查询 | `get_safebox_rule` | 按资源名查询规则详情，不返回密码哈希与凭据 Secret 名称 |
| 写入 | `create_safebox_rule` | 创建规则；`displayName`、`pathPatterns`、`password` 必填，`targetType` 默认 ATTACHMENT |
| 写入 | `update_safebox_rule` | 按资源名更新规则；`password` 省略则保留原密码 |
| 写入 | `revoke_safebox_rule_access` | 轮换规则访问版本，使该规则已有授权与解锁会话立即失效 |
| 写入 | `delete_safebox_rule` | 删除规则；不存在返回 NOT_FOUND |
| 查询 | `preview_safebox_rule_match` | 预览资源路径命中的启用规则，可按 `targetType` 过滤，无解锁副作用 |
| 查询 | `list_safebox_grants` | 分页查询临时授权（不返回凭据），可按 `ruleName` 过滤 |
| 写入 | `create_safebox_grant` | 为命中指定规则的路径创建临时授权；`ruleName`、`path`、`type` 必填；`credential` 仅本次返回一次 |
| 写入 | `revoke_safebox_grant` | 按资源名立即撤销授权；已撤销时幂等 |
| 写入 | `delete_safebox_grant` | 删除授权，仅允许删除已撤销授权，否则返回 INVALID_ARGUMENT |

## 输入与输出

- 分页参数 `page` 从 1 开始，`size` 默认 20、最大 100。
- 枚举筛选使用枚举名称：保护对象类型 `ATTACHMENT`/`ROUTE`/`SITE`，授权类型 `SHARE`/`CODE`。
- `create_safebox_grant` 的 `expiresAt` 为 ISO-8601 瞬时时间（如 `2026-12-25T00:00:00Z`），缺省 24 小时，须在 60 秒至 30 天之间；路径须当前命中 `ruleName` 对应的启用规则，否则返回 INVALID_ARGUMENT。
- `update_safebox_rule` 为整体替换语义：`displayName`、`pathPatterns` 必填，`enabled`/`targetType`/`priority`/`ttlSeconds` 省略时回退服务默认值。
- 规则输出为显式白名单字段，不返回 `passwordHash`、`credentialSecretName` 与 Extension metadata。
- 错误统一返回结构化的 `INVALID_ARGUMENT`、`NOT_FOUND`、`CONFLICT`、`FORBIDDEN`、`TOOL_TIMEOUT`、`INTERNAL`。

## 未暴露的能力

- 浏览器侧解锁、Cookie 登录、分享/访问码兑换等交互流程继续由公开路由与过滤器提供；访问码兑换依赖请求态，不适合无状态 MCP 工具。

## 验证

```bash
./gradlew test --tests 'site.muyin.safebox.*' -x processResources -x processUiResources
```

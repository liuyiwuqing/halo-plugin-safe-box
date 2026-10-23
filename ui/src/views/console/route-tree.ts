import type { SafeBoxRule, SafeBoxRuleTargetType } from '../../api'

export type RuleTargetFilter = SafeBoxRuleTargetType | ''

interface RouteTreeNode {
  key: string
  label: string
  path: string
  targetType?: SafeBoxRuleTargetType
  rules: SafeBoxRule[]
  children: Map<string, RouteTreeNode>
}

export interface RouteTreeRow {
  key: string
  label: string
  path: string
  targetType?: SafeBoxRuleTargetType
  depth: number
  rules: SafeBoxRule[]
  enabledCount: number
  hasChildren: boolean
  expanded: boolean
  childCount: number
  isRoot: boolean
}

export interface RouteBreadcrumbItem {
  label: string
  path: string
  key?: string
  current: boolean
}

interface PathPatternMatch {
  pattern: string
  specificity: number
}

export interface RouteRuleMatch {
  rule: SafeBoxRule
  pattern: string
  routePath: string
  specificity: number
  priority: number
  inherited: boolean
  rank: number
  finalHit: boolean
}

const TARGET_LABELS: Record<SafeBoxRuleTargetType, string> = {
  ATTACHMENT: '附件',
  ROUTE: '指定路由',
  SITE: '全站私密',
}

export function ruleTargetType(rule: SafeBoxRule): SafeBoxRuleTargetType {
  return rule.spec?.targetType || 'ATTACHMENT'
}

export function targetTypeLabel(targetType?: SafeBoxRuleTargetType) {
  return targetType ? TARGET_LABELS[targetType] : '全部资源'
}

export function displayPatterns(rule: SafeBoxRule) {
  const patterns = rule.spec?.pathPatterns?.filter(Boolean) || []
  if (!patterns.length && ruleTargetType(rule) === 'SITE') {
    return ['/**']
  }
  return patterns
}

export function normalizeRoutePattern(value: string) {
  // 规则中的问号表示单字符通配符，不能按 URL 查询参数截断。
  const trimmed = value.trim()
  if (!trimmed) {
    return ''
  }
  const cleanPath = trimmed.replace(/\/{2,}/g, '/').replace(/\/+$/, '')
  return cleanPath.startsWith('/') ? cleanPath || '/' : `/${cleanPath}`
}

export function normalizeResourcePath(value: string) {
  let path = value.trim()
  if (/^(?:[a-z][a-z\d+.-]*:)?\/\//i.test(path)) {
    try {
      path = new URL(path, 'http://localhost').pathname
    } catch {
      return ''
    }
  }
  return normalizeRoutePattern(stripQueryAndFragment(path))
}

export function routePathFromPattern(pattern: string) {
  const normalized = normalizeRoutePattern(pattern)
  if (normalized.endsWith('/**')) {
    return normalized.slice(0, -3) || '/'
  }
  return normalized
}

export function buildRouteTreeRows(
  items: SafeBoxRule[],
  collapsedKeys: Set<string>,
  targetTypeFilter: RuleTargetFilter = '',
) {
  const root: RouteTreeNode = {
    key: targetTypeFilter ? `${targetTypeFilter}:/` : 'ALL:/',
    label: targetTypeLabel(targetTypeFilter || undefined),
    path: '/',
    targetType: targetTypeFilter || undefined,
    rules: [],
    children: new Map(),
  }
  const targetRoots = new Map<SafeBoxRuleTargetType, RouteTreeNode>()

  const rootForRule = (rule: SafeBoxRule) => {
    const targetType = ruleTargetType(rule)
    if (targetTypeFilter) {
      return root
    }
    const existing = targetRoots.get(targetType)
    if (existing) {
      return existing
    }
    const targetRoot: RouteTreeNode = {
      key: `${targetType}:/`,
      label: targetTypeLabel(targetType),
      path: '/',
      targetType,
      rules: [],
      children: new Map(),
    }
    targetRoots.set(targetType, targetRoot)
    root.children.set(targetType, targetRoot)
    return targetRoot
  }

  items.forEach((rule) => {
    const targetType = ruleTargetType(rule)
    if (targetTypeFilter && targetType !== targetTypeFilter) {
      return
    }
    displayPatterns(rule).forEach((pattern) => {
      const routePath = routePathFromPattern(pattern)
      const segments = routePath.split('/').filter(Boolean)
      let current = rootForRule(rule)

      if (!segments.length) {
        addRuleToRoute(current, rule)
        return
      }

      segments.forEach((segment) => {
        const childPath = current.path === '/' ? `/${segment}` : `${current.path}/${segment}`
        const existing = current.children.get(segment)
        if (existing) {
          current = existing
          return
        }

        const child: RouteTreeNode = {
          key: `${current.targetType || targetType}:${childPath}`,
          label: segment,
          path: childPath,
          targetType: current.targetType || targetType,
          rules: [],
          children: new Map(),
        }
        current.children.set(segment, child)
        current = child
      })

      addRuleToRoute(current, rule)
    })
  })

  const rows: RouteTreeRow[] = []
  const appendNode = (node: RouteTreeNode, depth: number) => {
    const children = Array.from(node.children.values()).sort((left, right) =>
      left.label.localeCompare(right.label),
    )
    const hasChildren = children.length > 0
    const expanded = !collapsedKeys.has(node.key)

    rows.push({
      key: node.key,
      label: node.label,
      path: node.path,
      targetType: node.targetType,
      depth,
      rules: node.rules,
      enabledCount: node.rules.filter((rule) => rule.spec?.enabled !== false).length,
      hasChildren,
      expanded,
      childCount: children.length,
      isRoot: node === root,
    })

    if (!expanded) {
      return
    }

    children.forEach((child) => appendNode(child, depth + 1))
  }

  appendNode(root, 0)
  return rows
}

export function buildRouteBreadcrumbs(
  rowOrPath: RouteTreeRow | string | null,
): RouteBreadcrumbItem[] {
  const path = typeof rowOrPath === 'string' ? rowOrPath : rowOrPath?.path || '/'
  const targetType = typeof rowOrPath === 'string' ? undefined : rowOrPath?.targetType
  const normalizedPath = normalizeRoutePattern(path || '/')
  const segments = normalizedPath.split('/').filter(Boolean)
  const breadcrumbs: RouteBreadcrumbItem[] = [
    {
      label: targetTypeLabel(targetType),
      path: '/',
      key: targetType ? `${targetType}:/` : undefined,
      current: normalizedPath === '/',
    },
  ]

  let currentPath = ''
  segments.forEach((segment) => {
    currentPath = currentPath ? `${currentPath}/${segment}` : `/${segment}`
    breadcrumbs.push({
      label: segment,
      path: currentPath,
      key: targetType ? `${targetType}:${currentPath}` : undefined,
      current: currentPath === normalizedPath,
    })
  })

  return breadcrumbs
}

export function buildRouteRuleMatches(
  items: SafeBoxRule[],
  path: string,
  targetTypeFilter: RuleTargetFilter = '',
) {
  const normalizedPath = normalizeResourcePath(path || '/')
  if (!normalizedPath) {
    return []
  }

  const matches: RouteRuleMatch[] = []
  items.forEach((rule) => {
    if (rule.spec?.enabled === false) {
      return
    }
    const targetType = ruleTargetType(rule)
    if (targetTypeFilter && targetType !== targetTypeFilter) {
      return
    }
    const pathMatch = findBestMatch(displayPatterns(rule), normalizedPath)
    if (!pathMatch) {
      return
    }
    const routePath = routePathFromPattern(pathMatch.pattern)
    matches.push({
      rule,
      pattern: pathMatch.pattern,
      routePath,
      specificity: pathMatch.specificity,
      priority: rulePriority(rule),
      inherited: routePath !== normalizedPath,
      rank: 0,
      finalHit: false,
    })
  })

  matches.sort(compareRouteRuleMatches)

  return matches.map((match, index) => ({
    ...match,
    rank: index + 1,
    finalHit: index === 0,
  }))
}

function addRuleToRoute(node: RouteTreeNode, rule: SafeBoxRule) {
  const name = rule.metadata?.name
  if (name && node.rules.some((item) => item.metadata?.name === name)) {
    return
  }
  node.rules.push(rule)
}

function findBestMatch(patterns: string[], path: string) {
  return patterns
    .map((pattern) => matchPattern(pattern, path))
    .filter((match): match is PathPatternMatch => !!match)
    .sort((left, right) => right.specificity - left.specificity)[0]
}

function matchPattern(pattern: string, path: string) {
  if (!pattern.trim() || !path.trim()) {
    return null
  }
  const normalizedPattern = normalizeRoutePattern(pattern)
  const normalizedPath = normalizeResourcePath(path)
  if (!new RegExp(toRegex(normalizedPattern)).test(normalizedPath)) {
    return null
  }
  return {
    pattern: normalizedPattern,
    specificity: specificity(normalizedPattern),
  }
}

function toRegex(pattern: string) {
  if (pattern === '/' || pattern === '/**') {
    return '^/.*$'
  }
  if (!containsWildcard(pattern)) {
    return `^${escapeRegex(pattern)}(?:/.*)?$`
  }
  const includesDescendants = pattern.endsWith('/**')
  const effectivePattern = includesDescendants ? pattern.slice(0, -3) : pattern
  let regex = '^'
  for (let index = 0; index < effectivePattern.length; index++) {
    const current = effectivePattern[index]
    if (current === '*') {
      const doubleStar = effectivePattern[index + 1] === '*'
      if (doubleStar) {
        regex += '.*'
        index++
      } else {
        regex += '[^/]*'
      }
      continue
    }
    if (current === '?') {
      regex += '[^/]'
      continue
    }
    regex += escapeRegex(current)
  }
  return includesDescendants ? `${regex}(?:/.*)?$` : `${regex}$`
}

function specificity(pattern: string) {
  let wildcardCount = 0
  let literalLength = 0
  let segmentCount = 0
  let inSegment = false
  const effectivePattern = pattern.endsWith('/**') ? pattern.slice(0, -3) : pattern

  for (let index = 0; index < effectivePattern.length; index++) {
    const current = effectivePattern[index]
    if (current === '*' || current === '?') {
      wildcardCount++
      inSegment = false
      continue
    }
    if (current === '/') {
      inSegment = false
      continue
    }
    literalLength++
    if (!inSegment) {
      segmentCount++
      inSegment = true
    }
  }

  return segmentCount * 1000 + literalLength - wildcardCount * 100
}

function compareRouteRuleMatches(left: RouteRuleMatch, right: RouteRuleMatch) {
  if (left.priority !== right.priority) {
    return right.priority - left.priority
  }
  return right.specificity - left.specificity
}

function rulePriority(rule: SafeBoxRule) {
  return rule.spec?.priority ?? 0
}

function stripQueryAndFragment(path: string) {
  const queryIndex = path.indexOf('?')
  const fragmentIndex = path.indexOf('#')
  let endIndex = path.length
  if (queryIndex >= 0) {
    endIndex = Math.min(endIndex, queryIndex)
  }
  if (fragmentIndex >= 0) {
    endIndex = Math.min(endIndex, fragmentIndex)
  }
  return path.slice(0, endIndex)
}

function containsWildcard(pattern: string) {
  return pattern.includes('*') || pattern.includes('?')
}

function escapeRegex(value: string) {
  return value.replace(/[\\.[\]{}()*+\-?^$|]/g, '\\$&')
}

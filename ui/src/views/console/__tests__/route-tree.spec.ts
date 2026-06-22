import { describe, expect, it } from 'vitest'
import type { SafeBoxRule } from '../../../api'
import { buildRouteRuleMatches } from '../route-tree'

describe('route-tree', () => {
  it('separates direct rules from inherited effective rules and marks final hit priority', () => {
    const matches = buildRouteRuleMatches(
      [
        rule('inherited-low', 0, '/upload'),
        rule('disabled', 100, '/upload/private/reports', false),
        rule('direct', 10, '/upload/private/reports'),
        rule('inherited-high', 50, '/upload/private'),
      ],
      '/upload/private/reports',
    )

    expect(
      matches.map((match) => ({
        name: match.rule.metadata.name,
        inherited: match.inherited,
        rank: match.rank,
        finalHit: match.finalHit,
        routePath: match.routePath,
      })),
    ).toEqual([
      {
        name: 'inherited-high',
        inherited: true,
        rank: 1,
        finalHit: true,
        routePath: '/upload/private',
      },
      {
        name: 'direct',
        inherited: false,
        rank: 2,
        finalHit: false,
        routePath: '/upload/private/reports',
      },
      {
        name: 'inherited-low',
        inherited: true,
        rank: 3,
        finalHit: false,
        routePath: '/upload',
      },
    ])
  })

  it('uses specificity as the final hit tie breaker when priority is equal', () => {
    const matches = buildRouteRuleMatches(
      [
        rule('parent', 10, '/upload/private'),
        rule('child', 10, '/upload/private/reports'),
      ],
      '/upload/private/reports',
    )

    expect(matches.map((match) => match.rule.metadata.name)).toEqual(['child', 'parent'])
    expect(matches[0]).toMatchObject({
      rank: 1,
      finalHit: true,
      inherited: false,
    })
  })
})

function rule(name: string, priority: number, pathPattern: string, enabled = true): SafeBoxRule {
  return {
    apiVersion: 'safebox.muyin.site/v1alpha1',
    kind: 'SafeBoxRule',
    metadata: {
      name,
    },
    spec: {
      displayName: name,
      enabled,
      pathPatterns: [pathPattern],
      priority,
    },
  } as SafeBoxRule
}

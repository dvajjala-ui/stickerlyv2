// The admin against contracts/admin-actions.json: which named actions it asks for, and which tables it still uses directly.
import { describe, expect, it } from 'vitest'
import contract from '../../../contracts/admin-actions.json'

const files = import.meta.glob<string>(['../**/*.ts', '../**/*.tsx', '!../**/*.test.ts'], { query: '?raw', import: 'default', eager: true })
const source = Object.values(files).join('\n')
const used = (pattern: RegExp) => [...new Set([...source.matchAll(pattern)].map((m) => m[1]))].sort()

describe('the admin contract', () => {
  it('asks only for actions the platform offers, and uses every one', () => {
    expect(used(/\.rpc\(\s*'([a-z_]+)'/g)).toEqual(Object.keys(contract.actions).sort())
  })

  it('uses no table directly that is not listed (move it to a named action instead)', () => {
    expect(used(/(?<!storage\s*)\.from\(\s*'([a-z_]+)'\)/g)).toEqual(contract.tables_used_directly)
  })

  it('sends the arguments each action takes', () => {
    for (const [, name, args] of source.matchAll(/\.rpc\(\s*'([a-z_]+)',\s*\{([^}]*)\}/g)) {
      const known: string[] = contract.actions[name as keyof typeof contract.actions].args
      for (const [, arg] of args.matchAll(/\b(p_[a-z_]+)/g)) expect(known, name).toContain(arg)
    }
  })
})

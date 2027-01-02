import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { supabasePacks } from '../api/packs'
import { supabaseSources } from '../api/sources'
import { supabaseStickers } from '../api/stickers'
import { afterFilter, cursorOf, type OrderKey } from './keyset'

const KEYS: OrderKey[] = [{ column: 'score', nullable: true }, { column: 'at' }, { column: 'id', asc: true }]

describe('the rows after a cursor', () => {
  it('asks for what sorts after it, key by key, with empty values last', () => {
    expect(cursorOf({ id: 'a', score: 7, at: '2026-01-02T03:04:05.123456+00:00' }, KEYS)).toEqual([7, '2026-01-02T03:04:05.123456+00:00', 'a'])
    expect(afterFilter(KEYS, [7, 'T', 'a'])).toBe(
      'or(score.lt.7,score.is.null),and(score.eq.7,at.lt."T"),and(score.eq.7,at.eq."T",id.gt."a")',
    )
    expect(afterFilter(KEYS, [null, 'T', 'a'])).toBe('and(score.is.null,at.lt."T"),and(score.is.null,at.eq."T",id.gt."a")')
  })
})

function recorder() {
  const calls: URL[] = []
  const client = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
    accessToken: async () => 'test-access-token',
    global: {
      async fetch(input) {
        calls.push(new URL(String(input)))
        return Response.json([{ id: 'z', created_at: 'C', collected_at: 'C', updated_at: 'U' }], { headers: { 'content-range': '0-0/8' } })
      },
    },
  })
  return { client, calls }
}

describe('a page after a cursor (Supabase)', () => {
  const cases = [
    ['pictures', (c: ReturnType<typeof recorder>['client']) => supabaseSources(c).list({}, { offset: 60, limit: 60, after: ['T', 'a'] }),
      '(collected_at.lt."T",and(collected_at.eq."T",id.gt."a"))', ['C', 'z']],
    ['stickers', (c: ReturnType<typeof recorder>['client']) => supabaseStickers(c).list({ sort: 'created' }, { offset: 60, limit: 60, after: ['T', 'a'] }),
      '(created_at.lt."T",and(created_at.eq."T",id.gt."a"))', ['C', 'z']],
    ['packs', (c: ReturnType<typeof recorder>['client']) => supabasePacks(c).list({}, { offset: 60, limit: 60, after: ['T', 'a'] }),
      '(updated_at.lt."T",and(updated_at.eq."T",id.gt."a"))', ['U', 'z']],
  ] as const

  it.each(cases)('filters %s instead of skipping rows by number, and counts the rows before too', async (_name, list, filter, next) => {
    const { client, calls } = recorder()
    const page = await list(client)
    expect(calls).toHaveLength(1)
    expect(calls[0].searchParams.get('or')).toBe(filter)
    expect(calls[0].searchParams.get('offset')).toBe('0')
    expect(calls[0].searchParams.get('limit')).toBe('60')
    expect(page.total).toBe(68)
    expect(page.next).toEqual(next)
  })
})

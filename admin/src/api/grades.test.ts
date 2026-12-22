import { describe, expect, it } from 'vitest'
import { emptyDemoDb } from './demo/db'
import { demoGrades } from './grades'

describe('sticker grades', () => {
  it('sets, replaces and clears one grade per sticker and counts today', async () => {
    const db = emptyDemoDb()
    const api = demoGrades(db)
    await api.set('s1', 'good')
    await api.set('s1', 'bad', '  words too small ')
    await api.set('s2', 'good')
    expect(await api.get('s1')).toMatchObject({ grade: 'bad', note: 'words too small' })
    expect(await api.summary('2000-01-01T00:00:00Z')).toEqual({ good: 1, bad: 1 })
    expect(await api.summary('2999-01-01T00:00:00Z')).toEqual({ good: 0, bad: 0 })
    expect((await api.list()).map((g) => g.sticker_id).sort()).toEqual(['s1', 's2'])
    await api.set('s1', null)
    expect(await api.get('s1')).toBeNull()
  })
})

import { describe, expect, it } from 'vitest'
import { mergeSettings } from './settings'

const row = (key: string, value: unknown) => ({ key, value, updated_at: '2026-12-31T00:00:00Z' })
const OFF = { metadata: false, embeddings: false, editor: false, cloud_backup: false, stock: false }

describe('switches set outside the panel', () => {
  it('reads each as on or off, and off where there is no row, as its reader does', () => {
    expect(mergeSettings([]).switches).toEqual(OFF)
    expect(mergeSettings([
      row('metadata', { enabled: true }), row('embeddings', { enabled: true }), row('editor', { captions: 'gpt' }),
      row('cloud_backup', { enabled: true }), row('harvest', { stock: true }),
    ]).switches).toEqual({ metadata: true, embeddings: true, editor: true, cloud_backup: true, stock: true })
    expect(mergeSettings([row('metadata', { enabled: 'yes' }), row('editor', { captions: 'off' }), row('cloud_backup', null)]).switches).toEqual(OFF)
  })
})

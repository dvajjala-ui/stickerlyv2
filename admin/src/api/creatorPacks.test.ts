import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { demoCreatorPacks, supabaseCreatorPacks, type CreatorProposal } from './creatorPacks'
import { emptyDemoDb } from './demo/db'

function proposal(id: string, at: string, review: CreatorProposal['review'] = null): CreatorProposal {
  return { id, creator_id: 'c1', submitted_at: at, title: 'Mere reactions', kind: 'static', rating: 'general', sticker_ids: ['a', 'b', 'c'], review }
}

describe('creator pack review', () => {
  it('lists pending proposals first and records one decision each in demo', async () => {
    const db = emptyDemoDb()
    db.creatorProposals = [
      proposal('old', '2026-12-20T00:00:00Z'),
      proposal('done', '2026-12-22T00:00:00Z', { decision: 'rejected', title: null, note: null, pack_id: null, reviewed_at: '2026-12-22T01:00:00Z' }),
      proposal('new', '2026-12-21T00:00:00Z'),
    ]
    const api = demoCreatorPacks(db)
    expect((await api.proposals()).map((p) => p.id)).toEqual(['new', 'old', 'done'])
    await expect(api.review('new', 'approved', '   ')).rejects.toThrow(/title/)
    await api.review('new', 'approved', '  Office   reactions ')
    expect(db.creatorProposals.find((p) => p.id === 'new')?.review?.title).toBe('Office reactions')
    await expect(api.review('new', 'rejected')).rejects.toThrow(/already reviewed/)
  })

  it('calls the review function with the admin title and note', async () => {
    const calls: { url: string; body: unknown }[] = []
    const client = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
      accessToken: async () => 'token',
      global: {
        async fetch(input, init) {
          calls.push({ url: String(input), body: init?.body ? JSON.parse(String(init.body)) : null })
          return Response.json('11111111-1111-4111-8111-111111111111')
        },
      },
    })
    const pack = await supabaseCreatorPacks(client).review('p1', 'approved', ' Office  reactions ', '  ok ')
    expect(pack).toBe('11111111-1111-4111-8111-111111111111')
    expect(calls[0].url).toContain('/rest/v1/rpc/review_creator_pack')
    expect(calls[0].body).toEqual({ p_proposal: 'p1', p_decision: 'approved', p_title: 'Office reactions', p_note: 'ok' })
  })
})

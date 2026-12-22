// creator_pack_proposals + creator_pack_reviews (20261220000005, 20261223000002): creators propose packs of their own
// published stickers; an admin approves one into a DRAFT pack with a title the admin typed, or rejects it.

import type { SupabaseClient } from '@supabase/supabase-js'
import { clone, delay, demoError, type DemoDb } from './demo/db'
import type { Iso, Uuid } from './types'
import { ApiError, unwrap } from './util'

export type ProposalDecision = 'approved' | 'rejected'

export interface CreatorProposal {
  id: Uuid
  creator_id: Uuid
  submitted_at: Iso
  /** The creator's suggestion only: an approved pack carries the title the admin types. */
  title: string
  kind: 'static' | 'animated'
  rating: 'general' | 'adult'
  sticker_ids: Uuid[]
  review: { decision: ProposalDecision; title: string | null; note: string | null; pack_id: Uuid | null; reviewed_at: Iso } | null
}

export interface CreatorPacksApi {
  /** Newest first, pending ones before reviewed ones. */
  proposals(): Promise<CreatorProposal[]>
  /** Returns the new draft pack's id when approved, null when rejected. */
  review(id: Uuid, decision: ProposalDecision, title?: string, note?: string): Promise<Uuid | null>
}

function ordered(rows: CreatorProposal[]): CreatorProposal[] {
  return [...rows].sort((a, b) => Number(!!a.review) - Number(!!b.review) || b.submitted_at.localeCompare(a.submitted_at))
}

function cleanTitle(decision: ProposalDecision, title?: string): string | null {
  const clean = (title ?? '').trim().split(/\s+/).join(' ')
  if (decision === 'approved' && !clean) throw new ApiError('Type the title the pack will carry')
  if (clean.length > 128) throw new ApiError('Keep the title under 128 characters')
  return clean || null
}

export function supabaseCreatorPacks(sb: SupabaseClient): CreatorPacksApi {
  return {
    async proposals() {
      const [p, r] = await Promise.all([
        sb.from('creator_pack_proposals').select('id,creator_id,submitted_at,title,kind,rating,sticker_ids').order('submitted_at', { ascending: false }).limit(200),
        sb.from('creator_pack_reviews').select('proposal_id,decision,title,note,pack_id,reviewed_at'),
      ])
      const proposals = unwrap(p, 'Load creator proposals') as unknown as Omit<CreatorProposal, 'review'>[]
      const reviews = unwrap(r, 'Load proposal reviews') as unknown as ({ proposal_id: Uuid } & NonNullable<CreatorProposal['review']>)[]
      const byId = new Map(reviews.map(({ proposal_id, ...rest }) => [proposal_id, rest]))
      return ordered(proposals.map((row) => ({ ...row, review: byId.get(row.id) ?? null })))
    },

    async review(id, decision, title, note) {
      const res = await sb.rpc('review_creator_pack', {
        p_proposal: id, p_decision: decision, p_title: cleanTitle(decision, title), p_note: note?.trim() || null,
      })
      return unwrap(res, decision === 'approved' ? 'Approve proposal' : 'Reject proposal') as Uuid | null
    },
  }
}

export function demoCreatorPacks(db: DemoDb): CreatorPacksApi {
  return {
    async proposals() {
      await delay(db)
      return ordered(clone(db.creatorProposals))
    },

    async review(id, decision, title, note) {
      await delay(db)
      const row = db.creatorProposals.find((p) => p.id === id)
      if (!row) throw demoError('no such proposal', 'P0001')
      if (row.review) throw demoError('proposal already reviewed', 'P0001')
      // The demo records the decision; it does not build the draft pack the database function creates.
      row.review = { decision, title: cleanTitle(decision, title), note: note?.trim() || null, pack_id: null, reviewed_at: new Date().toISOString() }
      return null
    },
  }
}

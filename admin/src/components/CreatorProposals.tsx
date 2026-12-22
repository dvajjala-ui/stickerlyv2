import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import type { CreatorProposal } from '../api/creatorPacks'
import { plural, timeAgo } from '../lib/format'
import { toError, useAsync } from '../lib/useAsync'
import { useToast } from '../lib/toast'
import { StickerImage } from './Media'
import { ErrorNote, Pill } from './ui'

function Members({ ids }: { ids: string[] }) {
  const stickers = useAsync(() => api.stickers.byIds(ids), [ids.join(',')])
  if (stickers.error) return <ErrorNote error={stickers.error} onRetry={stickers.reload} />
  const byId = new Map((stickers.data ?? []).map((s) => [s.id, s]))
  return (
    <div className="proposal-members">
      {ids.map((id) => {
        const s = byId.get(id)
        return s ? (
          <Link key={id} to={`/stickers?status=all&id=${id}`} title={s.caption ?? ''}>
            <StickerImage src={api.stickers.publicUrl(s.file_path)} alt={s.caption ?? 'sticker'} />
          </Link>
        ) : <span key={id} className="media-missing">{stickers.loading ? '…' : 'gone'}</span>
      })}
    </div>
  )
}

/**
 * Creator pack proposals waiting for a decision. Approving asks for the title the pack will carry (the creator's is
 * only a suggestion), re-checks every member in the database, and creates a DRAFT pack; publishing it is a separate
 * step in the pack editor. Before the review migration is applied the panel stays hidden.
 */
export function CreatorProposals() {
  const toast = useToast()
  const list = useAsync(() => api.creatorPacks.proposals(), [])
  const [busy, setBusy] = useState<string | null>(null)
  const [titles, setTitles] = useState<Record<string, string>>({})
  const [showDone, setShowDone] = useState(false)

  if (list.error) {
    const missing = /creator_pack_reviews|review_creator_pack|does not exist|schema cache/i.test(list.error.message)
    return missing ? null : <ErrorNote error={list.error} onRetry={list.reload} />
  }
  const rows = list.data ?? []
  const pending = rows.filter((p) => !p.review)
  const done = rows.filter((p) => p.review)
  if (!rows.length) return null

  const decide = async (p: CreatorProposal, decision: 'approved' | 'rejected') => {
    let note: string | undefined
    if (decision === 'rejected') {
      const typed = window.prompt('Reason for the creator (optional):')
      if (typed === null) return
      note = typed
    }
    setBusy(p.id)
    try {
      const pack = await api.creatorPacks.review(p.id, decision, decision === 'approved' ? titles[p.id] ?? p.title : undefined, note)
      toast(decision === 'approved' ? (pack ? 'Approved: a draft pack was created' : 'Approved') : 'Rejected')
      list.reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(null)
    }
  }

  return (
    <section className="card">
      <h2>Creator pack proposals <span className="muted small">{plural(pending.length, 'waiting')}</span></h2>
      {pending.map((p) => (
        <div key={p.id} className="proposal-row">
          <div className="pill-row">
            {p.rating === 'adult' ? <Pill tone="danger">18+</Pill> : <Pill>General</Pill>}
            <Pill tone={p.kind === 'animated' ? 'info' : 'neutral'}>{p.kind}</Pill>
            <span className="muted small">{plural(p.sticker_ids.length, 'sticker')} · {timeAgo(p.submitted_at)}</span>
          </div>
          <Members ids={p.sticker_ids} />
          <label className="field">
            <span>Pack title (you are responsible for it; the creator suggested “{p.title}”)</span>
            <input className="input" maxLength={128} value={titles[p.id] ?? p.title} disabled={busy === p.id}
              onChange={(e) => setTitles({ ...titles, [p.id]: e.target.value })} />
          </label>
          <div className="row-actions">
            <button className="btn btn-sm btn-volt" disabled={busy !== null} onClick={() => void decide(p, 'approved')}>
              Approve as draft pack
            </button>
            <button className="btn btn-sm btn-ghost" disabled={busy !== null} onClick={() => void decide(p, 'rejected')}>
              Reject
            </button>
          </div>
        </div>
      ))}
      {done.length > 0 && (
        <button className="btn btn-sm btn-ghost" onClick={() => setShowDone((v) => !v)}>
          {showDone ? 'Hide' : 'Show'} {plural(done.length, 'reviewed proposal')}
        </button>
      )}
      {showDone && done.map((p) => (
        <div key={p.id} className="proposal-row muted small">
          {p.review?.decision === 'approved' ? <Pill tone="ok">approved</Pill> : <Pill tone="warn">rejected</Pill>}{' '}
          {p.review?.title ?? p.title}
          {p.review?.pack_id && <> · <Link to={`/packs/${p.review.pack_id}`}>open draft pack</Link></>}
          {p.review?.note && <> · {p.review.note}</>}
        </div>
      ))}
    </section>
  )
}

import { useMemo, useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import { PACK_STATUSES, PACK_TYPES, type PackFilter, type PackRow, type PackStatus, type PackType } from '../api/types'
import { BulkConfirm } from '../components/BulkConfirm'
import { Icon } from '../components/Icon'
import { PublishWaitingPacks } from '../components/PublishWaiting'
import { StickerImage } from '../components/Media'
import { SearchBox } from '../components/SearchBox'
import { Empty, ErrorNote, Pager, Pill, Spinner, StatusPill } from '../components/ui'
import { bulkReport, canOfferAllMatching, collectAll, confirmText, needsConfirm, pastTense, runBatches, statusFor, type BulkAction } from '../lib/bulk'
import { timeAgo } from '../lib/format'
import { usePageFix } from '../lib/paging'
import { PACK_MIN } from '../lib/packRules'
import { useSelection, useUrlState } from '../lib/params'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

const PAGE = 50

export function Packs() {
  const { get, num, set } = useUrlState()
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  // "Select all N matching": every pack the current filter matches (up to the cap), tied to that filter.
  const [scope, setScope] = useState<{ key: string; rows: PackRow[]; total: number; truncated: boolean } | null>(null)
  // A pending delete / large publish confirmation, tied to the exact target it was asked for.
  const [pending, setPending] = useState<{ action: 'publish' | 'delete'; key: string } | null>(null)

  const filter: PackFilter = {
    pack_type: get('type') as PackType | undefined,
    status: get('status') as PackStatus | undefined,
    q: get('q'),
  }
  const filterKey = JSON.stringify(filter)
  const offset = num('offset') ?? 0
  const list = useAsync(() => api.packs.list(filter, { offset, limit: PAGE }), [filter.pack_type, filter.status, filter.q, offset])
  const rows = useMemo(() => list.data?.rows ?? [], [list.data])
  const ids = useMemo(() => rows.map((r) => r.id), [rows])
  const sel = useSelection(ids)
  usePageFix(offset, PAGE, list, (o) => set({ offset: o || null }))

  const pageSelected = rows.length > 0 && sel.count === rows.length
  const matchAll = scope && scope.key === filterKey && pageSelected ? scope : null
  if (scope && !matchAll) setScope(null)
  /** What every bulk action works on: all matching packs, or the selected ones on this page. */
  const target: PackRow[] = matchAll ? matchAll.rows : rows.filter((r) => sel.selected.has(r.id))
  const targetKey = matchAll ? `all:${filterKey}:${matchAll.rows.length}` : [...sel.selected].sort().join(',')
  const pendingAction = pending?.key === targetKey ? pending.action : null
  // Any change of selection or filter cancels a pending confirm for good, so it can't come back by itself.
  if (pending && !pendingAction) setPending(null)

  const bulk = async (fn: () => Promise<void>) => {
    setBusy(true)
    try {
      await fn()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  const finish = (message: string, tone: 'ok' | 'error') => {
    toast(message, tone)
    sel.clear()
    list.reload()
  }
  /** Archive or back to draft (reversible: no confirm) and publish (confirm when large). */
  const moveTo = (action: Exclude<BulkAction, 'delete'>) =>
    bulk(async () => {
      const status = statusFor('pack', action)
      // A pack with fewer than PACK_MIN live stickers is not shown by Discover; never publish one from here.
      const thin = action === 'publish' ? target.filter((p) => p.sticker_count < PACK_MIN).length : 0
      const send = action === 'publish' ? target.filter((p) => p.sticker_count >= PACK_MIN) : target
      const out = await runBatches(send.map((p) => p.id), (batch) => api.packs.setStatusMany(batch, status))
      const report = bulkReport(pastTense(action), send.length, out, thin ? { count: thin, why: `fewer than ${PACK_MIN} live stickers` } : null)
      finish(report.message, report.tone)
    })
  /** Permanent. Only reached through the confirm step; taken-down packs are skipped by the API. */
  const deleteSelected = () =>
    bulk(async () => {
      const out = await runBatches(target.map((p) => p.id), (batch) => api.packs.deleteMany(batch))
      const report = bulkReport(pastTense('delete'), target.length, out)
      finish(report.message, report.tone)
    })
  /** Collects every pack the filter matches (not just this page) for the bulk actions. */
  const selectAllMatching = () =>
    bulk(async () => {
      const all = await collectAll((o, limit) => api.packs.list(filter, { offset: o, limit }))
      setScope({ key: filterKey, rows: all.rows, total: all.total, truncated: all.truncated })
    })
  const runPending = (action: 'publish' | 'delete') => {
    setPending(null)
    return action === 'delete' ? deleteSelected() : moveTo('publish')
  }

  return (
    <div className="page">
      <div className="page-head">
        <h1>Packs</h1>
        <span className="muted">{list.data ? `${list.data.total} packs` : ''}</span>
        <div className="spacer" />
        {list.loading && <Spinner />}
        {rows.length > 0 && sel.count === 0 && (
          <button className="btn btn-sm" onClick={sel.selectAll}>
            Select page
          </button>
        )}
        <Link to="/packs/new" className="btn btn-volt">
          <Icon name="plus" size={15} /> New pack
        </Link>
      </div>

      <div className="toolbar">
        <SearchBox value={filter.q ?? ''} onSearch={(q) => set({ q })} placeholder="Search pack titles…" />
        <label className="filter">
          <span>type</span>
          <select className="select" value={filter.pack_type ?? ''} onChange={(e) => set({ type: e.target.value })}>
            <option value="">any</option>
            {PACK_TYPES.map((t) => (
              <option key={t} value={t}>
                {t}
              </option>
            ))}
          </select>
        </label>
        <label className="filter">
          <span>status</span>
          <select className="select" value={filter.status ?? ''} onChange={(e) => set({ status: e.target.value })}>
            <option value="">any</option>
            {PACK_STATUSES.map((s) => (
              <option key={s} value={s}>
                {s.replace('_', ' ')}
              </option>
            ))}
          </select>
        </label>
      </div>

      <PublishWaitingPacks onDone={list.reload} />

      {list.error && <ErrorNote error={list.error} onRetry={list.reload} />}
      {list.data && rows.length === 0 && offset === 0 && <Empty title="No packs match">Create one with “New pack”.</Empty>}

      <div className="pack-list">
        {rows.map((p) => {
          const selected = sel.selected.has(p.id)
          return (
            <div key={p.id} className={`pack-line ${selected ? 'is-selected' : ''}`}>
              <button
                type="button"
                className="pack-check"
                aria-pressed={selected}
                aria-label={selected ? `Deselect ${p.title}` : `Select ${p.title}`}
                onClick={(e) => sel.toggle(p.id, e.shiftKey)}
              >
                <span className="pack-check-box">
                  <Icon name="check" size={13} />
                </span>
              </button>
              <Link to={`/packs/${p.id}`} className="pack-row">
                <span className="pack-cover">{p.cover ? <StickerImage src={api.stickers.publicUrl(p.cover.file_path)} alt="" /> : <span className="media-missing">—</span>}</span>
                <span className="pack-title">
                  <strong>{p.title}</strong>
                  <span className="muted small">
                    {p.series ? `${p.series} · vol ${p.volume}` : p.category ?? ''}
                  </span>
                </span>
                <span className="pack-tags">
                  <Pill>{p.pack_type}</Pill>
                  <Pill tone={p.kind === 'animated' ? 'info' : 'neutral'}>{p.kind}</Pill>
                  {p.rating === 'adult' && <Pill tone="danger">18+</Pill>}
                </span>
                <span className="pack-count" title="Published stickers in the pack: what phones see">
                  <strong>{p.sticker_count}</strong> <span className="muted small">live</span>
                </span>
                <span className="pack-version muted small">v{p.version}</span>
                <span className="pack-status">
                  <StatusPill status={p.status} />
                </span>
                <span className="pack-updated muted small">{timeAgo(p.updated_at)}</span>
              </Link>
            </div>
          )
        })}
      </div>
      {list.data && <Pager offset={offset} limit={PAGE} total={list.data.total} onPage={(o) => set({ offset: o || null })} />}

      {sel.count > 0 && (
        <div className="bulkbar" role="region" aria-label="Selection actions">
          <span>
            <strong>{target.length}</strong> selected
            {matchAll && <span className="faint"> · all {matchAll.total} matching{matchAll.truncated ? `, first ${matchAll.rows.length} only` : ''}</span>}
          </span>
          <button className="btn btn-sm" onClick={sel.selectAll}>
            All on page
          </button>
          {!matchAll && canOfferAllMatching(sel.count, rows.length, list.data?.total ?? 0) && (
            <button className="btn btn-sm" disabled={busy} onClick={() => void selectAllMatching()}>
              Select all {list.data?.total} matching
            </button>
          )}
          <div className="spacer" />
          {pendingAction ? (
            <BulkConfirm
              text={confirmText('pack', pendingAction, target.length)}
              label={`${pendingAction === 'delete' ? 'Delete' : 'Publish'} ${target.length}`}
              danger={pendingAction === 'delete'}
              busy={busy}
              onConfirm={() => void runPending(pendingAction)}
              onCancel={() => setPending(null)}
            />
          ) : (
            <>
              <button
                className="btn btn-sm btn-volt"
                disabled={busy}
                title={`Packs with fewer than ${PACK_MIN} live stickers are skipped`}
                onClick={() => (needsConfirm('publish', target.length) ? setPending({ action: 'publish', key: targetKey }) : void moveTo('publish'))}
              >
                Publish
              </button>
              <button className="btn btn-sm" disabled={busy} onClick={() => void moveTo('draft')}>
                To draft
              </button>
              <button className="btn btn-sm btn-danger-outline" disabled={busy} onClick={() => void moveTo('archive')} title="Off Discover, still stored, can go back to draft">
                Archive
              </button>
              <button className="btn btn-sm btn-danger-outline" disabled={busy} onClick={() => setPending({ action: 'delete', key: targetKey })} title="Permanent. Asks to confirm first">
                <Icon name="trash" size={14} /> Delete…
              </button>
            </>
          )}
          <button className="btn-icon" onClick={sel.clear} aria-label="Clear selection">
            <Icon name="x" />
          </button>
        </div>
      )}
    </div>
  )
}

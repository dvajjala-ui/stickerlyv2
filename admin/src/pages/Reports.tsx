import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import { distinctReporters } from '../api/reports'
import type { PackRow, Report, ReportStatus, StickerRow } from '../api/types'
import { AnswerReport } from '../components/AnswerReport'
import { Icon } from '../components/Icon'
import { StickerImage } from '../components/Media'
import { Empty, ErrorNote, Pill, Segmented, Spinner, StatusPill } from '../components/ui'
import { fmtDateTime, timeAgo } from '../lib/format'
import { reportReasonLabel } from '../lib/labels'
import { announceReportsChanged } from '../lib/reference'
import { byUrgency, clockNote, dueAt, type ReportAction } from '../lib/reportClock'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

const URGENT = new Set<Report['reason']>(['minor', 'sexual'])

interface Group {
  key: string
  type: Report['target_type']
  id: string
  reports: Report[]
  sticker?: StickerRow
  pack?: PackRow | null
}

const DONE: Record<ReportAction, string> = {
  take_down: 'Taken down',
  remove_sticker: 'Sticker removed everywhere',
  keep_down: 'It stays down, reports closed',
  keep: 'It stays, reports closed',
  answer: 'Answered',
}

const statusOf = (g: Group) => g.sticker?.status ?? g.pack?.status

async function loadQueue(status: ReportStatus): Promise<{ groups: Group[]; total: number }> {
  const page = await api.reports.list(status, { offset: 0, limit: 200 })
  const byTarget = new Map<string, Group>()
  for (const r of page.rows) {
    const key = `${r.target_type}:${r.target_id}`
    const g = byTarget.get(key) ?? { key, type: r.target_type, id: r.target_id, reports: [] }
    g.reports.push(r)
    byTarget.set(key, g)
  }
  const groups = [...byTarget.values()]
  const stickerIds = groups.filter((g) => g.type === 'sticker').map((g) => g.id)
  const [stickers, packs] = await Promise.all([
    api.stickers.byIds(stickerIds),
    Promise.all(groups.filter((g) => g.type === 'pack').map((g) => api.packs.get(g.id))),
  ])
  const packById = new Map(packs.filter((p): p is PackRow => !!p).map((p) => [p.id, p]))
  for (const g of groups) {
    if (g.type === 'sticker') g.sticker = stickers.find((s) => s.id === g.id)
    else g.pack = packById.get(g.id) ?? null
  }
  return { groups, total: page.total }
}

export function Reports() {
  const toast = useToast()
  const [status, setStatus] = useState<ReportStatus>('open')
  const [busyKey, setBusyKey] = useState<string | null>(null)
  const [asking, setAsking] = useState<{ g: Group; action: ReportAction } | null>(null)
  const queue = useAsync(() => loadQueue(status), [status])

  const settled = (g: Group) => {
    queue.setData((d) => ({
      groups: (d?.groups ?? []).filter((x) => x.key !== g.key),
      total: Math.max(0, (d?.total ?? 0) - g.reports.length),
    }))
    announceReportsChanged()
  }

  const done = (g: Group, action: ReportAction, mails: number, filesLeft: number) => {
    setAsking(null)
    const mail = mails ? ` · ${mails} mail${mails === 1 ? '' : 's'} on the way` : ''
    if (filesLeft) toast(`${DONE[action]}, but a stored file could not be deleted yet. Take down the next one or try again later${mail}`, 'error')
    else toast(DONE[action] + mail)
    if (action === 'answer') queue.reload()
    else settled(g)
  }

  const run = async (g: Group, work: () => Promise<void>) => {
    setBusyKey(g.key)
    try {
      await work()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusyKey(null)
    }
  }
  const seen = (g: Group) =>
    run(g, async () => {
      await api.reports.markSeen(g.reports.map((r) => r.id))
      toast('The 24 hours stopped. It stays up until you decide')
      queue.reload()
    })
  const close = (g: Group) =>
    run(g, async () => {
      await api.reports.resolveTarget(g.id, 'actioned')
      toast('Reports closed')
      settled(g)
    })

  const groups = status === 'open' ? byUrgency((queue.data?.groups ?? []).map((g) => ({ ...g, hidden: statusOf(g) === 'hidden' }))) : (queue.data?.groups ?? [])

  return (
    <div className="page">
      <div className="page-head">
        <h1>Reports</h1>
        <span className="muted">{queue.data ? `${queue.data.total} ${status}` : ''}</span>
        <div className="spacer" />
        {queue.loading && <Spinner />}
        <button className="btn btn-sm" onClick={queue.reload}>
          <Icon name="refresh" size={14} /> Refresh
        </button>
      </div>
      <Segmented<ReportStatus>
        label="Report status"
        value={status}
        onChange={setStatus}
        options={[
          { value: 'open', label: 'Open' },
          { value: 'actioned', label: 'Taken down' },
          { value: 'dismissed', label: 'Dismissed' },
        ]}
      />
      {status === 'open' && (
        <p className="muted small">
          What runs out first is on top. A report you don't look at within 24 hours takes its sticker or pack down by itself,
          and it waits here with <strong>Pack down</strong> or <strong>Sticker down</strong> until you decide. Opening this page
          does not stop the time. <strong>I'll handle it</strong> does.
        </p>
      )}
      {queue.error && <ErrorNote error={queue.error} onRetry={queue.reload} />}
      {queue.data && groups.length === 0 && <Empty title={status === 'open' ? 'No open reports' : 'Nothing here'}>{status === 'open' ? 'All clear.' : ''}</Empty>}

      <div className="report-list">
        {groups.map((g) => {
          const oldest = g.reports.reduce((a, r) => (r.created_at < a ? r.created_at : a), g.reports[0].created_at)
          const targetStatus = statusOf(g)
          const alreadyDown = targetStatus === 'taken_down'
          const autoHidden = targetStatus === 'hidden'
          const busy = busyKey === g.key
          const note = clockNote(g.reports, g.type, autoHidden)
          const ask = (action: ReportAction) => setAsking({ g, action })
          const urgent = g.reports.some((r) => URGENT.has(r.reason))
          return (
            <article key={g.key} className={`report ${urgent && status === 'open' ? 'report-urgent' : ''}`}>
              <div className="report-target">
                {g.sticker ? (
                  <StickerImage src={api.stickers.publicUrl(g.sticker.file_path)} alt={g.sticker.caption ?? 'sticker'} size={96} />
                ) : g.pack?.cover ? (
                  <StickerImage src={api.stickers.publicUrl(g.pack.cover.file_path)} alt={g.pack.title} size={96} />
                ) : (
                  <div className="media-box report-missing">
                    <span className="media-missing">{g.type}</span>
                  </div>
                )}
              </div>
              <div className="report-body">
                <div className="report-title">
                  <Pill tone="ink">{g.type}</Pill>
                  {g.sticker && (
                    <Link to={`/stickers?status=${g.sticker.status}&id=${g.sticker.id}`}>
                      <strong>{g.sticker.caption || 'Sticker'}</strong>
                    </Link>
                  )}
                  {g.pack && (
                    <Link to={`/packs/${g.pack.id}`}>
                      <strong>{g.pack.title}</strong>
                    </Link>
                  )}
                  {!g.sticker && !g.pack && <span className="faint">target no longer exists</span>}
                  {targetStatus && <StatusPill status={targetStatus} />}
                  {autoHidden && distinctReporters(g.reports) > 1 && <Pill>{distinctReporters(g.reports)} people</Pill>}
                  {g.sticker?.rating === 'adult' || g.pack?.rating === 'adult' ? <Pill tone="danger">18+</Pill> : null}
                  {status === 'open' && (
                    <Pill tone={note.tone} title={`First report ${fmtDateTime(oldest)}`}>
                      {note.text}
                    </Pill>
                  )}
                </div>
                <ul className="report-items">
                  {g.reports.map((r) => (
                    <li key={r.id}>
                      {r.ticket && <code className="hash">{r.ticket}</code>}
                      <Pill tone={URGENT.has(r.reason) ? 'danger' : 'warn'}>{reportReasonLabel(r.reason)}</Pill>
                      <span className="report-details">{r.details || <span className="faint">no details</span>}</span>
                      <span className="muted small" title={fmtDateTime(r.created_at)}>
                        {timeAgo(r.created_at)}
                        {r.contact_email && <> · {r.answered_at ? 'answered' : 'wants an answer by mail'}</>}
                        {r.resolved_at && <> · resolved {timeAgo(r.resolved_at)}</>}
                      </span>
                    </li>
                  ))}
                </ul>
              </div>
              {status === 'open' && (
                <div className="report-actions">
                  {alreadyDown || (!g.sticker && !g.pack) ? (
                    <button className="btn" disabled={busy} onClick={() => void close(g)}>
                      {alreadyDown ? 'Already down · close' : 'Gone · close'}
                    </button>
                  ) : (
                    <>
                      <button className="btn btn-danger" disabled={busy} onClick={() => ask('take_down')}>
                        <Icon name="shield" size={15} /> Take down
                      </button>
                      {g.type === 'pack' && <button className="btn" disabled={busy} onClick={() => ask('remove_sticker')}>Remove one sticker</button>}
                      {autoHidden && <button className="btn" disabled={busy} onClick={() => ask('keep_down')}>Keep it down</button>}
                      <button className="btn" disabled={busy} onClick={() => ask('keep')}>{autoHidden ? 'Put it back' : 'Keep it'}</button>
                      {!autoHidden && dueAt(g.reports) !== null && <button className="btn btn-ghost" disabled={busy} onClick={() => void seen(g)}>I'll handle it</button>}
                      {g.reports.some((r) => r.contact_email) && <button className="btn btn-ghost" disabled={busy} onClick={() => ask('answer')}>Write to them</button>}
                    </>
                  )}
                </div>
              )}
            </article>
          )
        })}
      </div>
      {asking && (
        <AnswerReport about={asking.g} action={asking.action} onClose={() => setAsking(null)} onDone={(mails, left) => done(asking.g, asking.action, mails, left)} />
      )}
    </div>
  )
}

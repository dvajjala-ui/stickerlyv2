import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import { SOURCE_STATUSES, WAITING_STATUSES, type Json } from '../api/types'
import { Icon } from '../components/Icon'
import { ErrorNote, Pill, Spinner, StatusPill } from '../components/ui'
import { fmtDateTime, fmtDay, fmtDuration, istDate, istDayStart, plural, timeAgo } from '../lib/format'
import { tally } from '../lib/grading'
import { headline, needsYou, quietWarnings, workerHealth } from '../lib/health'
import { stageLabel } from '../lib/labels'
import { autoPublishes } from '../lib/packTabs'
import { useAsync } from '../lib/useAsync'

function compact(v: Json | null): string {
  if (v === null || typeof v !== 'object') return v === null ? '' : String(v)
  if (Array.isArray(v)) return v.map((x) => compact(x)).join(', ')
  return Object.entries(v)
    .map(([k, x]) => (x !== null && typeof x === 'object' && !Array.isArray(x) ? `${k} (${compact(x)})` : `${k.replace(/_/g, ' ')} ${compact(x)}`))
    .join(' · ')
}

function Meter({ label, used, limit, hint }: { label: string; used: number; limit: number; hint?: string }) {
  const ratio = limit > 0 ? used / limit : used > 0 ? Infinity : 0
  const tone = ratio > 1 ? 'danger' : ratio >= 0.8 ? 'warn' : 'ok'
  return (
    <div className="meter">
      <div className="meter-head">
        <span className="meter-label">{label}</span>
        <span className="meter-value">
          <strong>{used}</strong>
          <span className="muted"> / {limit > 0 ? limit : 'off'}</span>
        </span>
      </div>
      <div className={`meter-track meter-${tone}`} role="meter" aria-valuenow={used} aria-valuemin={0} aria-valuemax={limit} aria-label={label}>
        <span style={{ width: `${Math.min(100, (Number.isFinite(ratio) ? ratio : 1) * 100)}%` }} />
      </div>
      {hint && <div className="meter-hint muted">{hint}</div>}
    </div>
  )
}

/** A read the page can do without (for example a table whose migration is not applied yet). */
const optional = <T,>(read: Promise<T>): Promise<T | null> => read.catch(() => null)

export function Overview() {
  // Re-read on Refresh/Retry so a page left open past midnight (IST) counts the new day, not yesterday.
  const [now, setNow] = useState(() => new Date())
  const since = istDayStart(now).toISOString()
  const { data, error, loading, reload } = useAsync(async () => {
    const [created, published, packsToday, packsLive, openReports, pipeline, usage, settings, runs, uploads, proposals, drafts, grades, lastCollected, lastPack] =
      await Promise.all([
        api.stickers.countSince('created_at', since),
        api.stickers.countSince('published_at', since),
        api.packs.countSince('published_at', since),
        api.packs.countLive(),
        api.reports.countOpen(),
        api.sources.countByStatus(),
        api.aiCalls.usageSince(since),
        api.settings.load(),
        api.workerRuns.recent(30),
        optional(api.sources.list({ collector: 'creator' }, { offset: 0, limit: 200 })),
        optional(api.creatorPacks.proposals()),
        optional(api.packs.list({ status: 'draft' }, { offset: 0, limit: 200 })),
        optional(api.grades.list()),
        api.sources.lastCollected().catch(() => undefined),
        api.packs.lastPublished().catch(() => undefined),
      ])
    return { created, published, packsToday, packsLive, openReports, pipeline, usage, settings, runs, uploads, proposals, drafts, grades, lastCollected, lastPack }
  }, [since])

  const waiting = data ? WAITING_STATUSES.reduce((n, s) => n + data.pipeline[s], 0) : 0
  const uploadsToday = data?.uploads ? data.uploads.rows.filter((r) => Date.parse(r.collected_at) >= Date.parse(since)).length : null
  const proposals = data?.proposals ? data.proposals.filter((p) => !p.review).length : null
  const ownDrafts = data?.drafts ? data.drafts.rows.filter((p) => !autoPublishes(p.pack_type)).length : null
  const quiet = data ? quietWarnings(data) : []
  const health = data ? headline(workerHealth(data.runs), quiet) : null
  const todo = data
    ? needsYou({ openReports: data.openReports, proposals, ownDrafts, failedSources: data.pipeline.failed, grades: data.grades && tally(data.grades) })
    : []
  const tiles: { label: string; value: number | string; to: string; sub?: string; alert?: boolean }[] = data
    ? [
        { label: 'Pictures waiting', value: waiting, sub: `${data.pipeline.analyzed} ready to make`, to: '/sources?status=waiting' },
        { label: 'New user uploads', value: uploadsToday ?? '-', sub: data.uploads ? `${data.uploads.total} in total` : undefined, to: '/sources?collector=creator' },
        { label: 'Published today', value: data.published, sub: `${plural(data.created, 'sticker')} made`, to: '/stickers?status=published&sort=published' },
        { label: 'Open reports', value: data.openReports, to: '/reports', alert: data.openReports > 0 },
        { label: 'Packs to review', value: proposals === null && ownDrafts === null ? '-' : (proposals ?? 0) + (ownDrafts ?? 0), to: '/packs?tab=building' },
        { label: 'Packs live', value: data.packsLive, sub: `${data.packsToday} published today`, to: '/packs' },
      ]
    : []
  const budgets = data?.settings.budgets
  const refresh = () => {
    setNow(new Date())
    reload()
  }

  return (
    <div className="page">
      <div className="page-head">
        <h1>Today</h1>
        <span className="muted">{fmtDay(istDate(now))} · IST</span>
        <div className="spacer" />
        {loading && <Spinner />}
        <button className="btn btn-sm" onClick={refresh}>
          <Icon name="refresh" size={14} /> Refresh
        </button>
      </div>
      {error && <ErrorNote error={error} onRetry={refresh} />}

      {health && (
        <div className={`note health ${health.tone === 'ok' ? 'note-ok' : health.tone === 'warn' ? 'note-warn' : 'note-danger'}`} role="status">
          <Icon name={health.tone === 'ok' ? 'check' : 'alert'} size={18} />
          <span>
            <strong>{health.title}</strong> <span className="small">{health.detail}</span>
          </span>
        </div>
      )}

      {quiet.map((w) => (
        <div key={w.to} className="note health note-warn" role="status">
          <Icon name="alert" size={18} />
          <span>
            <strong>{w.title}</strong> <span className="small">{w.detail}</span> <Link to={w.to}>{w.action}</Link>
          </span>
        </div>
      ))}

      {data && (
        <section className="card">
          <h2>Needs you now</h2>
          {todo.length === 0 ? (
            <p className="muted">Nothing needs you right now.</p>
          ) : (
            <ul className="todo-list">
              {todo.map((t) => (
                <li key={t.key}>
                  <Link to={t.to} className={t.urgent ? 'is-urgent' : ''}>
                    <span>{t.text}</span>
                    <Icon name="right" size={16} />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      <div className="stats">
        {tiles.map((t) => (
          <Link key={t.label} to={t.to} className={`stat ${t.alert ? 'stat-alert' : ''}`}>
            <span className="stat-value">{t.value}</span>
            <span className="stat-label">{t.label}</span>
            {t.sub && <span className="stat-sub">{t.sub}</span>}
          </Link>
        ))}
        {!data && !error && Array.from({ length: 6 }, (_, i) => <div key={i} className="stat stat-skeleton" />)}
      </div>

      {data && budgets && (
        <div className="grid-2">
          <section className="card">
            <h2>AI use today against the daily limit</h2>
            <Meter label="Reading pictures" used={data.usage.vision} limit={budgets.vision_per_day} />
            <Meter label="Writing (captions, checks, titles, trends)" used={data.usage.text} limit={budgets.text_per_day} />
            <Meter label="Drawing pictures" used={data.usage.image} limit={data.settings.art.restyle || data.settings.art.trending ? data.settings.art.per_day : 0} />
            <Meter label="New stickers" used={data.created} limit={budgets.max_new_stickers_per_day} />
            <p className="muted small">
              {data.usage.total} calls today, {data.usage.failed} failed. Change the limits in{' '}
              <Link to="/settings">Settings</Link>.
            </p>
          </section>
          <section className="card">
            <h2>Where collected pictures are</h2>
            <div className="pipeline">
              {SOURCE_STATUSES.map((s) => (
                <Link key={s} to={`/sources?status=${s}`} className="pipeline-step">
                  <span className="pipeline-count">{data.pipeline[s]}</span>
                  <StatusPill status={s} />
                </Link>
              ))}
            </div>
            <p className="muted small">A picture moves from New to Used (stickers were made from it). A failed one stops after 5 tries.</p>
          </section>
        </div>
      )}

      {data && (
        <section className="card">
          <details>
          <summary className="summary-head">Automatic runs, step by step</summary>
          {data.runs.length === 0 ? (
            <p className="muted">No runs recorded yet.</p>
          ) : (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Step</th>
                    <th>Started</th>
                    <th>Took</th>
                    <th>Result</th>
                    <th>Summary</th>
                  </tr>
                </thead>
                <tbody>
                  {data.runs.slice(0, 12).map((r) => (
                    <tr key={r.id}>
                      <td>
                        <strong>{stageLabel(r.stage)}</strong>
                      </td>
                      <td title={fmtDateTime(r.started_at)}>{timeAgo(r.started_at)}</td>
                      <td>{r.finished_at ? fmtDuration(new Date(r.finished_at).getTime() - new Date(r.started_at).getTime()) : '-'}</td>
                      <td>
                        {r.ok === null ? <Pill tone="warn">Running</Pill> : r.ok ? <Pill tone="ok">Done</Pill> : <Pill tone="danger">Failed</Pill>}
                      </td>
                      <td className="cell-summary">{compact(r.summary)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          </details>
        </section>
      )}
    </div>
  )
}

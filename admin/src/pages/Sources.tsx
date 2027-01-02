import { useCallback, useMemo, useState, type DragEvent, type ReactNode } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import {
  NSFW_LEVELS, SOURCE_FORMATS, SOURCE_KINDS, SOURCE_LANGUAGES, SOURCE_STATUSES,
  type SourceFilter, type SourceSort, type SourceSummary,
} from '../api/types'
import { Drawer } from '../components/Drawer'
import { Icon } from '../components/Icon'
import { JsonView } from '../components/JsonView'
import { SourceMedia, StickerImage } from '../components/Media'
import { SearchBox } from '../components/SearchBox'
import { Empty, ErrorNote, Kv, Pager, Pill, Spinner, StatusPill } from '../components/ui'
import { fmtBytes, fmtDate, fmtDateTime, fmtDuration, plural, safeHref } from '../lib/format'
import { prepareUpload } from '../lib/media'
import { keptPage, usePageFix } from '../lib/paging'
import { useSelection, useUrlState } from '../lib/params'
import { nsfwLabel, statusLabel } from '../lib/labels'
import { reasonText } from '../lib/reasons'
import { categoryOptions, useReference } from '../lib/reference'
import { COLLECTORS, collectorBadge, fmtBonus, fmtSignal, parseSignals } from '../lib/signals'
import {
  COLLECTION_KEYS, CONTENT_LABELS, creatorName, SOURCE_COLLECTIONS, SOURCE_FORMAT_LABELS, SOURCE_REGIONS, activeCollection,
  collectionParams, collectionUpdate, savedCollection, sourceAnalysis, sourceFormat, sourceLanguageLabel,
} from '../lib/sourceCatalog'
import { isPrivateClip } from '../lib/stickerRules'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

const PAGE = 48
// sources.apply skips taken-down rows and rows the worker holds a lease on (W5).
const SKIPPED_WHY = 'being processed right now (try again in a few minutes) or taken down'

function Select({ label, value, options, onChange }: { label: string; value: string; options: (string | { value: string; label: string })[]; onChange: (v: string) => void }) {
  return (
    <label className="filter">
      <span>{label}</span>
      <select className="select" value={value} onChange={(e) => onChange(e.target.value)}>
        <option value="">Any</option>
        {options.map((o) => {
          const opt = typeof o === 'string' ? { value: o, label: o.replace(/_/g, ' ') } : o
          return (
            <option key={opt.value} value={opt.value}>
              {opt.label}
            </option>
          )
        })}
      </select>
    </label>
  )
}

// ------------------------------------------------------------------ uploads

interface UploadItem {
  key: number
  name: string
  state: 'queued' | 'reading' | 'uploading' | 'created' | 'duplicate' | 'blocked' | 'error'
  detail?: string
  id?: string
}

let uploadSeq = 0

function useUploader(onFinished: () => void) {
  const [items, setItems] = useState<UploadItem[]>([])
  const update = (key: number, patch: Partial<UploadItem>) => setItems((all) => all.map((it) => (it.key === key ? { ...it, ...patch } : it)))
  const run = useCallback(
    async (files: File[]) => {
      if (!files.length) return
      const keys = files.map(() => ++uploadSeq)
      const batch = files.map((f, i) => ({ key: keys[i], name: f.name, state: 'queued' as const }))
      setItems((all) => [...batch, ...all].slice(0, 200))
      for (const [i, file] of files.entries()) {
        const key = keys[i]
        update(key, { state: 'reading' })
        try {
          const prepared = await prepareUpload(file)
          update(key, { state: 'uploading', detail: `${prepared.mime} · ${fmtBytes(prepared.bytes)}` })
          const out = await api.sources.upload(prepared)
          if (out.status === 'created') update(key, { state: 'created', id: out.id, detail: 'waiting to be read' })
          else if (out.status === 'duplicate') update(key, { state: 'duplicate', id: out.id, detail: 'you already have this one' })
          else update(key, { state: 'blocked', detail: out.reason })
        } catch (e) {
          update(key, { state: 'error', detail: toError(e).message })
        }
      }
      onFinished()
    },
    [onFinished],
  )
  return { items, run, clear: () => setItems([]) }
}

const UPLOAD_TONE: Record<UploadItem['state'], 'neutral' | 'ok' | 'warn' | 'danger' | 'info'> = {
  queued: 'neutral', reading: 'info', uploading: 'info', created: 'ok', duplicate: 'warn', blocked: 'danger', error: 'danger',
}

function UploadPanel({ items, onFiles, onClear, onOpen }: { items: UploadItem[]; onFiles: (f: File[]) => void; onClear: () => void; onOpen: (id: string) => void }) {
  const [over, setOver] = useState(false)
  return (
    <section className="card upload">
      <label
        className={`dropzone ${over ? 'is-over' : ''}`}
        onDragOver={(e) => {
          e.preventDefault()
          setOver(true)
        }}
        onDragLeave={() => setOver(false)}
        onDrop={(e) => {
          e.preventDefault()
          e.stopPropagation()
          setOver(false)
          onFiles([...e.dataTransfer.files])
        }}
      >
        <Icon name="upload" size={22} />
        <span>
          <strong>Drop images or clips here</strong> or click to choose. PNG, JPEG, WebP, GIF, MP4, WebM · max 10 MB each.
        </span>
        <span className="muted small">
          Checked in your browser first: ones you already have and taken-down ones are refused before anything uploads.
        </span>
        <input
          type="file"
          multiple
          accept="image/png,image/jpeg,image/webp,image/gif,video/mp4,video/webm"
          onChange={(e) => {
            onFiles([...(e.target.files ?? [])])
            e.target.value = ''
          }}
        />
      </label>
      {items.length > 0 && (
        <>
          <ul className="upload-list">
            {items.map((it) => (
              <li key={it.key}>
                <span className="upload-name" title={it.name}>
                  {it.name}
                </span>
                <Pill tone={UPLOAD_TONE[it.state]}>{it.state}</Pill>
                <span className="muted small">{it.detail}</span>
                {it.id && (
                  <button className="btn-link" onClick={() => onOpen(it.id!)}>
                    open
                  </button>
                )}
              </li>
            ))}
          </ul>
          <button className="btn btn-sm btn-ghost" onClick={onClear}>
            Clear list
          </button>
        </>
      )}
    </section>
  )
}

// ------------------------------------------------------------------ detail drawer

function SourceDrawer({ id, onClose, onChanged }: { id: string; onClose: () => void; onChanged: () => void }) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const { data, error, loading, reload } = useAsync(async () => {
    const src = await api.sources.get(id)
    if (!src) return null
    const [urls, stickers, intake] = await Promise.all([
      api.sources.signedUrls([src.storage_path]),
      api.stickers.bySource(id),
      // Before 20261223000001 is applied the table is missing: show the drawer without the record.
      api.sources.intakeRecords(id).catch(() => null),
    ])
    return { src, url: urls[src.storage_path], stickers, intake }
  }, [id])

  const reanalyze = async () => {
    setBusy(true)
    try {
      const changed = await api.sources.apply([id], 'reanalyze')
      if (changed.length) toast('The AI will read it again')
      else toast(`Not changed: ${SKIPPED_WHY}`, 'error')
      reload()
      onChanged()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const s = data?.src
  const sig = parseSignals(s?.prescreen)
  const analysis = sourceAnalysis(s?.analysis ?? null)
  const link = (url: string | null) => {
    const href = safeHref(url)
    return href ? (
      <a href={href} target="_blank" rel="noopener noreferrer" className="link-break">
        {url} <Icon name="external" size={12} />
      </a>
    ) : (
      url
    )
  }
  const flag = (v: boolean | null, yes: ReactNode, tone: 'danger' | 'warn' | 'info' = 'warn') =>
    v === null ? <Pill>unknown</Pill> : v ? <Pill tone={tone}>{yes}</Pill> : <Pill>no</Pill>

  return (
    <Drawer
      title={s ? <>Picture · {s.site}</> : 'Picture'}
      onClose={onClose}
      wide
      footer={
        s && (
          <>
            <button className="btn" disabled={busy || s.status === 'taken_down' || s.status === 'new'} onClick={() => void reanalyze()} title="Reads this picture again on the next automatic run">
              <Icon name="refresh" size={15} /> Analyze again
            </button>
            {safeHref(s.page_url) && (
              <a className="btn btn-ghost" href={safeHref(s.page_url)} target="_blank" rel="noopener noreferrer">
                Open original page <Icon name="external" size={13} />
              </a>
            )}
            {data?.url && (
              <a className="btn btn-ghost" href={data.url} target="_blank" rel="noopener noreferrer">
                Open file <Icon name="external" size={13} />
              </a>
            )}
          </>
        )
      }
    >
      {loading && !data && <Spinner label="Loading…" />}
      {error && <ErrorNote error={error} onRetry={reload} />}
      {data === null && <Empty title="Picture not found" />}
      {s && (
        <div className="detail">
          <div className="detail-media">
            <SourceMedia src={data?.url ?? null} mime={s.mime} nsfw={s.nsfw} alt={s.description ?? 'collected picture'} controls />
          </div>
          <div className="pill-row">
            <StatusPill status={s.status} />
            {s.sticker_score !== null && <Pill tone="ink">score {s.sticker_score}/10</Pill>}
            {s.kind && <Pill>{s.kind}</Pill>}
            {s.category && <Pill>{s.category}</Pill>}
            {s.nsfw && s.nsfw !== 'none' && <Pill tone={s.nsfw === 'explicit' ? 'danger' : 'warn'}>{s.nsfw}</Pill>}
            {s.minors && <Pill tone="danger">minor</Pill>}
            {s.public_figure && <Pill tone="warn">{s.public_figure}</Pill>}
          </div>
          {creatorName(s) && <p className="note note-ok">User upload from <strong>{creatorName(s)}</strong></p>}
          {s.description && <p className="lead">{s.description}</p>}
          {s.status === 'rejected' && <div className="note note-danger">Rejected: {reasonText(s.last_error) || 'no reason recorded'}</div>}
          {s.status !== 'rejected' && s.last_error && <div className="note note-danger">Last error: {s.last_error}</div>}

          <h3>Where it came from</h3>
          <Kv
            rows={[
              ['Site', s.site],
              ['File link', link(s.source_url)],
              ['Page link', link(s.page_url)],
              [s.collector === 'creator' ? 'Creator name' : 'Author', s.author],
              ['License', s.license ? <>{s.license} <span className="faint">(as reported, unverified)</span></> : null],
              ['Collection topic', s.topic_hint
                ? <Link key="topic" to={`/sources?${new URLSearchParams({ topic: s.topic_hint })}`}>{s.topic_hint}</Link>
                : null],
              ['Collected', fmtDateTime(s.collected_at)],
            ]}
          />
          {data.intake === null ? (
            <p className="faint small">How it arrived is not available: the database needs an update.</p>
          ) : data.intake.length === 0 ? (
            <p className="faint small">No record of how this picture arrived.</p>
          ) : (
            <details className="json-block">
              <summary>As it arrived · {fmtDateTime(data.intake[0].recorded_at)}</summary>
              <Kv
                rows={[
                  ['Collector', data.intake[0].collector],
                  ['Site', data.intake[0].site],
                  ['Stored at', <code key="path">{data.intake[0].storage_bucket}/{data.intake[0].storage_path}</code>],
                  ['Page link', link(data.intake[0].page_url)],
                  ['File link', link(data.intake[0].source_url)],
                  ['Author', data.intake[0].author],
                  ['License', data.intake[0].license],
                  ['Collection topic', data.intake[0].topic_hint],
                  ['Fingerprint', <code key="sha">{data.intake[0].sha256.slice(0, 16)}…</code>],
                ]}
              />
            </details>
          )}

          <h3>Ranking signals</h3>
          <Kv
            rows={[
              ['Collector', <span key="col" title={collectorBadge(s.collector).title}><Pill tone={collectorBadge(s.collector).tone}>{collectorBadge(s.collector).label}</Pill></span>],
              ['Collector score', sig.harvest ? (
                <span key="hs">
                  <span className="signal-bar" aria-hidden="true"><span style={{ width: `${Math.round(Math.min(1, Math.max(0, sig.harvest.score ?? 0)) * 100)}%` }} /></span>
                  {fmtSignal(sig.harvest.score)} <span className="faint">of 1 · 0.30 popularity, 0.30 relevance, 0.20 licence, 0.20 fit</span>
                </span>
              ) : <span key="hs" className="faint">not from our own collector</span>],
              ['Found by search', sig.harvest?.arm ?? null],
              ['Popularity', sig.harvest ? fmtSignal(sig.harvest.popularity) : null],
              ['Relevance', sig.harvest ? fmtSignal(sig.harvest.relevance) : null],
              ['Licence risk', sig.harvest ? <>{fmtSignal(sig.harvest.licenseRisk)} <span className="faint">(0 safest)</span></> : null],
              ['Sticker fit', sig.harvest ? fmtSignal(sig.harvest.fit) : null],
              ['Signal bonus', sig.signalBonus !== null ? <>{fmtBonus(sig.signalBonus)} <span className="faint">points from the collector score and how well this site and topic did before</span></> : null],
              ['Text bonus', sig.textBonus !== null ? fmtBonus(sig.textBonus) : null],
              ['First check score', s.prescreen_score !== null ? <>{s.prescreen_score} <span className="faint">(only used to decide what is read first)</span></> : null],
              ['Same template as', sig.templateOf ? (
                sig.templateOf.kind === 'unknown' || !sig.templateOf.id ? sig.templateOf.raw : (
                  <Link key="tpl" to={sig.templateOf.kind === 'source' ? `/sources?id=${sig.templateOf.id}` : `/stickers?status=all&id=${sig.templateOf.id}`}>
                    {sig.templateOf.kind} {sig.templateOf.id.slice(0, 8)}
                  </Link>
                )
              ) : null],
            ]}
          />

          <h3>AI analysis</h3>
          <Kv
            rows={[
              ['Kind / category', [s.kind, s.category].filter(Boolean).join(' · ') || null],
              ['Topic', analysis.topic],
              ['Reply context', analysis.replyContext],
              ['Reaction', analysis.reaction],
              ['Subject', analysis.subject],
              ['Region', analysis.region ? analysis.region.replace(/_/g, ' ') : null],
              ['Content labels', analysis.contentLabels],
              ['Meme template', analysis.template],
              ['Film', analysis.film],
              ['Film check', analysis.filmCheck],
              ['Famous line', analysis.dialogue],
              ['Song', analysis.song],
              ['Decade', analysis.era],
              ['Tags', s.tags.length ? s.tags.join(', ') : null],
              ['Search words from metadata', analysis.searchWords],
              ['Mood', s.mood.length ? s.mood.join(', ') : null],
              ['Emojis', s.emojis.length ? s.emojis.join(' ') : null],
              ['Has text', flag(s.has_text, 'yes', 'info')],
              ['Text read off the picture', s.ocr_text],
              ['Text (AI)', analysis.text],
              ['Text script', analysis.script],
              ['Language', sourceLanguageLabel(s.language ?? 'unknown')],
              ['Safety rating', s.nsfw ? nsfwLabel(s.nsfw) : null],
              ['Minors', flag(s.minors, 'yes', 'danger')],
              ['Real person', flag(s.real_person, 'yes')],
              ['Public figure', s.public_figure],
              ['Analyzed', s.analyzed_at ? fmtDateTime(s.analyzed_at) : null],
            ]}
          />
          <details className="json-block">
            <summary>All AI notes</summary>
            <JsonView value={s.analysis} />
          </details>
          <details className="json-block">
            <summary>First check notes (score {s.prescreen_score ?? 'none'})</summary>
            <JsonView value={s.prescreen} />
          </details>

          <h3>Stickers made from it</h3>
          {data.stickers.length === 0 ? (
            <p className="muted small">None yet.</p>
          ) : (
            <div className="mini-grid">
              {data.stickers.map((st) => (
                <Link key={st.id} to={`/stickers?status=${st.status}&id=${st.id}`} className="mini" title={st.caption ?? ''}>
                  {isPrivateClip(st.file_path) ? <Pill tone="info">Private clip</Pill>
                    : <StickerImage src={api.stickers.publicUrl(st.file_path)} alt={st.caption ?? 'sticker'} />}
                  <StatusPill status={st.status} />
                </Link>
              ))}
            </div>
          )}

          <h3>File</h3>
          <Kv
            rows={[
              ['Type', s.mime],
              ['Size', `${fmtBytes(s.bytes)}${s.width ? ` · ${s.width}×${s.height}` : ''}`],
              ['Frames / duration', `${s.frames} · ${fmtDuration(s.duration_ms)}`],
              ['SHA-256', <code key="sha" className="hash">{s.sha256}</code>],
              ['pHash', s.phash ? <code key="phash" className="hash">{s.phash}</code> : null],
              ['Storage', <code key="path" className="hash">sources/{s.storage_path}</code>],
              ['Attempts', `${s.attempts}${s.locked_until ? ` · locked until ${fmtDateTime(s.locked_until)}` : ''}`],
            ]}
          />
        </div>
      )}
    </Drawer>
  )
}

// ------------------------------------------------------------------ page

export function Sources() {
  const { params, get, num, set } = useUrlState()
  const ref = useReference()
  const toast = useToast()
  const [showUpload, setShowUpload] = useState(false)
  const [busy, setBusy] = useState(false)

  const filter: SourceFilter = useMemo(
    () => ({
      status: get('status') as SourceFilter['status'],
      site: get('site'),
      collector: get('collector'),
      kind: get('kind'),
      format: get('format') as SourceFilter['format'],
      language: get('language') as SourceFilter['language'],
      category: get('category'),
      topicHint: get('topic'),
      region: get('region'),
      reaction: get('reaction'),
      subject: get('subject'),
      label: get('label'),
      film: get('film'),
      filmCheck: get('film_check'),
      filmYear: get('film_year'),
      filmId: get('film_id'),
      nsfw: get('nsfw') as SourceFilter['nsfw'],
      minors: get('minors') as SourceFilter['minors'],
      hasText: get('text') as SourceFilter['hasText'],
      q: get('q'),
      sort: (get('sort') as SourceSort | undefined) ?? 'collected',
    }),
    [get],
  )
  const offset = num('offset') ?? 0
  const openId = get('id')
  const filterKey = JSON.stringify(filter)

  const list = useAsync(() => keptPage(`sources ${filterKey}`, offset, PAGE, (req) => api.sources.list(filter, req)), [filterKey, offset])
  const sites = useAsync(() => api.sources.sites(), [])
  const rows: SourceSummary[] = useMemo(() => list.data?.rows ?? [], [list.data])
  const paths = rows.map((r) => r.storage_path).join('|')
  const urls = useAsync<Record<string, string>>(
    () => (rows.length ? api.sources.signedUrls(rows.map((r) => r.storage_path)) : Promise.resolve({})),
    [paths],
  )
  const ids = useMemo(() => rows.map((r) => r.id), [rows])
  const sel = useSelection(ids)
  usePageFix(offset, PAGE, list, (o) => set({ offset: o || null }))
  /** undefined while signing, null when this file has no URL (missing object or signing failed). */
  const tileSrc = (path: string) => urls.data?.[path] ?? (urls.loading ? undefined : null)

  const reloadList = list.reload
  const uploader = useUploader(useCallback(() => reloadList(), [reloadList]))
  const onPageDrop = (e: DragEvent) => {
    if (!e.dataTransfer.files.length) return
    e.preventDefault()
    setShowUpload(true)
    void uploader.run([...e.dataTransfer.files])
  }

  const reanalyzeSelected = async () => {
    setBusy(true)
    try {
      const changed = await api.sources.apply(sel.ids, 'reanalyze')
      const skipped = sel.count - changed.length
      toast(
        `${plural(changed.length, 'picture')} will be read again` +
          (skipped ? ` · ${skipped} not changed: ${SKIPPED_WHY}` : ''),
        skipped ? 'error' : 'ok',
      )
      sel.clear()
      list.reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const activeFilters = COLLECTION_KEYS.filter((k) => params.get(k))
  const uploadsView = get('collector') === 'creator'
  // The filters behind "More filters": how many of them are set, so a closed panel never hides an active one.
  const moreCount = ['site', 'topic', 'category', 'format', 'language', 'region', 'label', 'reaction', 'subject', 'text', 'minors', 'film', 'film_check', 'film_year', 'film_id', 'collector']
    .filter((k) => params.get(k) && !(k === 'collector' && uploadsView)).length
  const clearFilters = () => set(Object.fromEntries(activeFilters.map((k) => [k, null])))
  const saved = useAsync(() => api.sources.savedCollections(), [])
  const savedViews = useMemo(() => (saved.data ?? []).map(savedCollection), [saved.data])
  const collection = useMemo(() => activeCollection(params, savedViews), [params, savedViews])

  const saveView = async () => {
    const label = window.prompt('Name this view (it saves the current filters, not the pictures):')
    if (label === null) return
    try {
      await api.sources.saveCollection(label, collectionParams(params))
      toast('View saved')
      saved.reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    }
  }

  const deleteView = async (id: string, label: string) => {
    if (!window.confirm(`Remove the saved view “${label}”? The pictures it shows stay as they are.`)) return
    try {
      await api.sources.deleteCollection(id)
      if (collection?.id === `saved:${id}`) set(collectionUpdate({ id: '', label: '', hint: '', params: {} }))
      saved.reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    }
  }

  return (
    <div className="page" onDragOver={(e) => e.dataTransfer.types.includes('Files') && e.preventDefault()} onDrop={onPageDrop}>
      <div className="page-head">
        <h1>Pictures</h1>
        <span className="muted">{list.data ? plural(list.data.total, 'picture') : ''}</span>
        <div className="spacer" />
        {list.loading && <Spinner />}
        <button className={`btn ${showUpload ? 'btn-ink' : 'btn-volt'}`} onClick={() => setShowUpload((v) => !v)}>
          <Icon name="upload" size={15} /> Upload
        </button>
      </div>

      {showUpload && <UploadPanel items={uploader.items} onFiles={(f) => void uploader.run(f)} onClear={uploader.clear} onOpen={(id) => set({ id })} />}

      <div className="tabs" role="group" aria-label="Which pictures">
        <button type="button" aria-pressed={!uploadsView} className={uploadsView ? '' : 'is-on'} onClick={() => set({ collector: null })}>
          All pictures
        </button>
        <button type="button" aria-pressed={uploadsView} className={uploadsView ? 'is-on' : ''} onClick={() => set(collectionUpdate(SOURCE_COLLECTIONS[0]))}>
          User uploads
        </button>
      </div>

      <div className="collections">
        <span className="muted small">Quick views</span>
        {SOURCE_COLLECTIONS.filter((c) => c.id !== 'uploads').map((c) => (
          <button
            key={c.id}
            type="button"
            title={c.hint}
            aria-pressed={collection?.id === c.id}
            className={`btn btn-sm ${collection?.id === c.id ? 'btn-volt' : 'btn-ghost'}`}
            onClick={() => set(collection?.id === c.id ? collectionUpdate({ id: '', label: '', hint: '', params: {} }) : collectionUpdate(c))}
          >
            {c.label}
          </button>
        ))}
        {savedViews.map((c) => {
          const rowId = c.id.slice('saved:'.length)
          return (
            <span key={c.id} className="saved-view">
              <button
                type="button"
                title={c.hint}
                aria-pressed={collection?.id === c.id}
                className={`btn btn-sm ${collection?.id === c.id ? 'btn-volt' : 'btn-ghost'}`}
                onClick={() => set(collection?.id === c.id ? collectionUpdate({ id: '', label: '', hint: '', params: {} }) : collectionUpdate(c))}
              >
                {c.label}
              </button>
              <button type="button" className="btn btn-sm btn-ghost" aria-label={`Remove saved view ${c.label}`} onClick={() => void deleteView(rowId, c.label)}>
                ×
              </button>
            </span>
          )
        })}
        {activeFilters.length > 0 && !collection && !saved.error && (
          <button type="button" className="btn btn-sm btn-ink" onClick={() => void saveView()}>
            Save this view
          </button>
        )}
      </div>

      <div className="toolbar">
        <SearchBox value={filter.q ?? ''} onSearch={(q) => set({ q })} placeholder="Search reactions, text, creator name…" />
        <Select label="Status" value={filter.status ?? ''} options={['waiting', ...SOURCE_STATUSES].map((value) => ({ value, label: statusLabel(value) }))} onChange={(v) => set({ status: v })} />
        <Select label="Kind" value={filter.kind ?? ''} options={[...SOURCE_KINDS]} onChange={(v) => set({ kind: v })} />
        <Select label="Safety rating" value={filter.nsfw ?? ''} options={[...NSFW_LEVELS, 'unknown'].map((value) => ({ value, label: nsfwLabel(value) }))} onChange={(v) => set({ nsfw: v })} />
        <label className="filter">
          <span>Sort</span>
          <select className="select" value={filter.sort} onChange={(e) => set({ sort: e.target.value === 'collected' ? null : e.target.value })}>
            <option value="collected">Newest</option>
            <option value="score">Sticker score</option>
            <option value="analyzed">Recently read</option>
          </select>
        </label>
        {activeFilters.length > 0 && (
          <button className="btn btn-sm btn-ghost" onClick={clearFilters}>
            Clear filters
          </button>
        )}
      </div>

      <details className="filters">
        <summary>
          <Icon name="filter" size={14} /> More filters{moreCount > 0 && <Pill tone="volt">{moreCount} on</Pill>}
        </summary>
        <div className="filters-grid">
          <SearchBox value={filter.topicHint ?? ''} onSearch={(topic) => set({ topic })} placeholder="Exact collection topic" />
          <SearchBox value={filter.reaction ?? ''} onSearch={(reaction) => set({ reaction })} placeholder="Exact reaction (facepalm)" />
          <SearchBox value={filter.subject ?? ''} onSearch={(subject) => set({ subject })} placeholder="Exact subject (baby, dog)" />
          <SearchBox value={filter.film ?? ''} onSearch={(film) => set({ film })} placeholder="Film or show" />
          <SearchBox value={filter.filmYear ?? ''} onSearch={(v) => set({ film_year: v })} placeholder="Film year (1994)" />
          <SearchBox value={filter.filmId ?? ''} onSearch={(v) => set({ film_id: v })} placeholder="Film's Wikidata id (Q123)" />
          <Select label="Film check" value={filter.filmCheck ?? ''} options={[{ value: 'found', label: 'On Wikidata' }, { value: 'missing', label: 'Not on Wikidata' }]} onChange={(v) => set({ film_check: v })} />
          <Select label="Site" value={filter.site ?? ''} options={sites.data ?? []} onChange={(v) => set({ site: v })} />
          <Select label="Category" value={filter.category ?? ''} options={categoryOptions(ref.categories, filter.category)} onChange={(v) => set({ category: v })} />
          <Select label="Format" value={filter.format ?? ''} options={SOURCE_FORMATS.map((value) => ({ value, label: SOURCE_FORMAT_LABELS[value] }))} onChange={(v) => set({ format: v })} />
          <Select label="Language" value={filter.language ?? ''} options={[...SOURCE_LANGUAGES, 'unknown'].map((value) => ({ value, label: sourceLanguageLabel(value) }))} onChange={(v) => set({ language: v })} />
          <Select label="Region" value={filter.region ?? ''} options={SOURCE_REGIONS.map((value) => ({ value, label: value.replace('_', ' ') }))} onChange={(v) => set({ region: v })} />
          <Select label="Content label" value={filter.label ?? ''} options={[...CONTENT_LABELS]} onChange={(v) => set({ label: v })} />
          <Select label="Text on picture" value={filter.hasText ?? ''} options={['yes', 'no', 'unknown']} onChange={(v) => set({ text: v })} />
          <Select label="Possible child" value={filter.minors ?? ''} options={['yes', 'no', 'unknown']} onChange={(v) => set({ minors: v })} />
          <Select label="Collected by" value={filter.collector ?? ''} options={COLLECTORS.map((value) => ({ value, label: collectorBadge(value).label }))} onChange={(v) => set({ collector: v })} />
        </div>
      </details>

      {list.error && <ErrorNote error={list.error} onRetry={list.reload} />}
      {urls.error && <ErrorNote error={urls.error} onRetry={urls.reload} />}
      {list.loading && !list.data && <Spinner label="Loading pictures…" />}
      {list.data && rows.length === 0 && offset === 0 && (
        uploadsView && activeFilters.length === 1 ? (
          <Empty title="No user uploads yet">Pictures app users send in appear here after the next automatic run takes them in.</Empty>
        ) : (
          <Empty title="No pictures match">
            {activeFilters.length > 0 ? <button className="btn btn-sm" onClick={clearFilters}>Clear filters</button> : 'Upload pictures to get started.'}
          </Empty>
        )
      )}

      <div className="tiles">
        {rows.map((r) => {
          const selected = sel.selected.has(r.id)
          const format = sourceFormat(r)
          const provenance = safeHref(r.page_url)
          return (
            <article key={r.id} className={`tile ${selected ? 'is-selected' : ''}`}>
              <div className="tile-media">
                <SourceMedia src={tileSrc(r.storage_path)} mime={r.mime} nsfw={r.nsfw} alt={r.description ?? r.site} />
              </div>
              <button
                className="tile-check"
                aria-pressed={selected}
                aria-label={selected ? 'Deselect' : 'Select'}
                onClick={(e) => {
                  e.stopPropagation()
                  sel.toggle(r.id, e.shiftKey)
                }}
              >
                <Icon name="check" size={14} />
              </button>
              <div className="tile-badges">
                <StatusPill status={r.status} />
              </div>
              <div className="tile-meta">
                <button type="button" className="tile-title tile-open" title={r.description ?? ''} onClick={() => set({ id: r.id })}>
                  {r.description ?? <span className="faint">Not read yet</span>}
                </button>
                <div className="tile-sub">
                  {creatorName(r) ? <strong title="User upload">by {creatorName(r)}</strong> : <span>{[r.site, r.author].filter(Boolean).join(' · ')}</span>}
                  <span title={fmtDateTime(r.collected_at)}>{fmtDate(r.collected_at)}</span>
                </div>
                {r.topic_hint && <div className="tile-sub" title={r.topic_hint}>Topic: {r.topic_hint}</div>}
                {r.mood.length > 0 && <div className="tile-sub" title={r.mood.join(', ')}>{r.mood.join(', ')}</div>}
                <div className="tile-flags">
                  <span title={collectorBadge(r.collector).title}>{collectorBadge(r.collector).label}</span>
                  {r.kind && <span>{r.kind.replace(/_/g, ' ')}</span>}
                  {format && <span>{SOURCE_FORMAT_LABELS[format]}</span>}
                  {r.language && r.language !== 'none' && <span>{sourceLanguageLabel(r.language)}</span>}
                  {r.nsfw && r.nsfw !== 'none' && <Pill tone={r.nsfw === 'explicit' ? 'danger' : 'warn'}>{nsfwLabel(r.nsfw)}</Pill>}
                  {r.minors && <Pill tone="warn">Possible minor</Pill>}
                  {provenance && (
                    <a href={provenance} target="_blank" rel="noopener noreferrer" title="Open the page this picture came from">
                      Original page <Icon name="external" size={11} />
                    </a>
                  )}
                </div>
                {r.status === 'rejected' && (
                  <div className="tile-reasons" title={reasonText(r.last_error) || 'No reason recorded'}>
                    {reasonText(r.last_error) || 'No reason recorded'}
                  </div>
                )}
              </div>
            </article>
          )
        })}
      </div>

      {list.data && <Pager offset={offset} limit={PAGE} total={list.data.total} onPage={(o) => set({ offset: o || null })} />}

      {sel.count > 0 && (
        <div className="bulkbar" role="region" aria-label="Selection actions">
          <span>
            <strong>{sel.count}</strong> selected
          </span>
          <button className="btn btn-sm" onClick={sel.selectAll}>
            Select page
          </button>
          <div className="spacer" />
          <button className="btn btn-sm" disabled={busy} onClick={() => void reanalyzeSelected()} title="Reads these pictures again on the next automatic run">
            Analyze again
          </button>
          <button className="btn-icon" onClick={sel.clear} aria-label="Clear selection">
            <Icon name="x" />
          </button>
        </div>
      )}

      {openId && <SourceDrawer id={openId} onClose={() => set({ id: null })} onChanged={list.reload} />}
    </div>
  )
}

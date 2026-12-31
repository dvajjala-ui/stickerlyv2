import { useMemo } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import { PACK_TYPES, type PackFilter, type PackRow, type PackType } from '../api/types'
import { CreatorProposals } from '../components/CreatorProposals'
import { Icon } from '../components/Icon'
import { StickerImage } from '../components/Media'
import { SearchBox } from '../components/SearchBox'
import { Empty, ErrorNote, Pager, Pill, Spinner } from '../components/ui'
import { plural, timeAgo } from '../lib/format'
import { PACK_TABS, draftProgress, packNote, packPill, packTab, tabStatus, type PackTab } from '../lib/packTabs'
import { keptPage, usePageFix } from '../lib/paging'
import { useUrlState } from '../lib/params'
import { useReference } from '../lib/reference'
import { useAsync } from '../lib/useAsync'

const PAGE = 50

const EMPTY: Record<PackTab, { title: string; text: string }> = {
  active: { title: 'No active packs yet', text: 'A pack moves here when it goes public.' },
  building: { title: 'No building packs', text: 'StickerDock starts a series pack when it finds similar stickers.' },
  archived: { title: 'Nothing archived or down', text: 'Archived, taken-down and hidden packs show here.' },
}

function PackLine({ p, tab, publishAt }: { p: PackRow; tab: PackTab; publishAt: number }) {
  // Only a series draft goes public by count; a draft of any other type waits for someone to publish it.
  const progress = tab === 'building' ? draftProgress(p, publishAt) : null
  const note = packNote(p)
  const pill = packPill(p)
  return (
    <Link to={`/packs/${p.id}`} className="pack-row">
      <span className="pack-cover">{p.cover ? <StickerImage src={api.stickers.publicUrl(p.cover.file_path)} alt="" /> : <span className="media-missing">No cover</span>}</span>
      <span className="pack-title">
        <strong>{p.title}</strong>
        <span className="muted small">{p.series && !p.community ? `${p.series} · vol ${p.volume}` : p.category?.replace(/_/g, ' ') ?? ''}</span>
        {note && <span className="muted small">{note}</span>}
      </span>
      <span className="pack-tags">
        {p.rating === 'adult' ? <Pill tone="danger">18+</Pill> : <Pill>General</Pill>}
        <Pill tone={p.kind === 'animated' ? 'info' : 'neutral'}>{p.kind === 'animated' ? 'Moving' : 'Still'}</Pill>
        <Pill>{p.community ? 'Community' : p.pack_type}</Pill>
        {p.film && <Pill>{p.film}</Pill>}
      </span>
      {progress ? (
        <span className="pack-count" title={progress.hint}>
          <strong>{progress.text}</strong>
          <span className="meter-track" aria-hidden="true">
            <span style={{ width: `${progress.percent}%` }} />
          </span>
        </span>
      ) : (
        <span className="pack-count" title={tab === 'active' ? 'Published stickers in the pack: what phones see' : 'Published stickers in the pack'}>
          <strong>{p.sticker_count}</strong> <span className="muted small">{p.sticker_count === 1 ? 'sticker' : 'stickers'}</span>
        </span>
      )}
      <span className="pack-version muted small">v{p.version}</span>
      <span className="pack-status">
        <Pill tone={pill.tone}>{pill.label}</Pill>
      </span>
      <span className="pack-updated muted small">{timeAgo(p.updated_at)}</span>
    </Link>
  )
}

export function Packs() {
  const { get, num, set } = useUrlState()
  const ref = useReference()
  const tab = packTab(get('tab'))
  const source = get('source')
  const filter: PackFilter = useMemo(
    () => ({
      status: tabStatus(tab),
      pack_type: get('type') as PackType | undefined,
      q: get('q'),
      source: source === 'community' || source === 'stickerdock' ? source : undefined,
    }),
    [get, tab, source],
  )
  const offset = num('offset') ?? 0
  const list = useAsync(() => keptPage(`packs ${JSON.stringify(filter)}`, offset, PAGE, (req) => api.packs.list(filter, req)), [JSON.stringify(filter), offset])
  const rows = useMemo(() => list.data?.rows ?? [], [list.data])
  usePageFix(offset, PAGE, list, (o) => set({ offset: o || null }))

  return (
    <div className="page">
      <div className="page-head">
        <h1>Packs</h1>
        <span className="muted">{list.data ? plural(list.data.total, 'pack') : ''}</span>
        <div className="spacer" />
        {list.loading && <Spinner />}
        <Link to="/packs/new" className="btn btn-volt">
          <Icon name="plus" size={15} /> Create pack
        </Link>
      </div>

      {tab !== 'archived' && <CreatorProposals />}

      {tab === 'archived' ? (
        <p className="muted small">
          Open an archived pack to restore it to draft. Packs hidden by reports are restored from <Link to="/reports">Reports</Link>;
          taken-down packs stay down.
        </p>
      ) : (
        <p className="muted small">
          StickerDock builds series packs from similar stickers and makes each one public at {ref.packPublishAt} stickers (see{' '}
          <Link to="/settings">Settings</Link>). Packs of other types go public only when you publish them.
        </p>
      )}

      <div className="tabs" role="tablist">
        {PACK_TABS.map((t) => (
          <button key={t.value} role="tab" aria-selected={tab === t.value} className={tab === t.value ? 'is-on' : ''} onClick={() => set({ tab: t.value === 'active' ? null : t.value })}>
            {t.label}
          </button>
        ))}
      </div>

      <div className="toolbar">
        <SearchBox value={filter.q ?? ''} onSearch={(q) => set({ q })} placeholder="Search pack titles…" />
        <label className="filter">
          <span>Source</span>
          <select className="select" value={filter.source ?? ''} onChange={(e) => set({ source: e.target.value })}>
            <option value="">All sources</option>
            <option value="stickerdock">StickerDock</option>
            <option value="community">Community</option>
          </select>
        </label>
        <label className="filter">
          <span>Type</span>
          <select className="select" value={filter.pack_type ?? ''} onChange={(e) => set({ type: e.target.value })}>
            <option value="">Any</option>
            {PACK_TYPES.map((t) => (
              <option key={t} value={t}>
                {t}
              </option>
            ))}
          </select>
        </label>
      </div>

      {list.error && <ErrorNote error={list.error} onRetry={list.reload} />}
      {list.data && rows.length === 0 && offset === 0 && <Empty title={EMPTY[tab].title}>{EMPTY[tab].text}</Empty>}

      <div className="pack-list">
        {rows.map((p) => (
          <PackLine key={p.id} p={p} tab={tab} publishAt={ref.packPublishAt} />
        ))}
      </div>
      {list.data && <Pager offset={offset} limit={PAGE} total={list.data.total} onPage={(o) => set({ offset: o || null })} />}
    </div>
  )
}

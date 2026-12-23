import { useState } from 'react'
import { api } from '../api'
import type { PackTheme, StickerKind, StickerRow } from '../api/types'
import { chunk } from '../api/util'
import { useAsync } from '../lib/useAsync'
import { StickerImage } from './Media'
import { SearchBox } from './SearchBox'
import { ErrorNote, Field, Pager, Spinner } from './ui'

const PAGE = 12
const eligible = (s: StickerRow) => s.status === 'published' && s.rating === 'general' && s.recipe !== 'motion'
const label = (s: StickerRow) => s.caption || s.description || 'Untitled sticker'

export function PackThemesEditor({ themes, categories, onChange, disabled }: {
  themes: PackTheme[]
  categories: string[]
  onChange: (themes: PackTheme[]) => void
  disabled: boolean
}) {
  const [selected, setSelected] = useState('')
  const theme = themes.find((t) => t.id === selected) ?? themes[0]
  const add = () => {
    const category = categories.find((c) => c !== 'adult')
    if (!category) return
    const id = `theme-${crypto.randomUUID()}`
    onChange([...themes, { id, category, title: '', description: '', sticker_ids: [] }])
    setSelected(id)
  }
  return (
    <fieldset className="form" disabled={disabled}>
      <div className="form-row">
        {theme && <Field label="Theme"><select className="select" value={theme.id} onChange={(e) => setSelected(e.target.value)}>
          {themes.map((t) => <option key={t.id} value={t.id}>{t.title.trim() || 'New theme'}</option>)}
        </select></Field>}
        <button type="button" className="btn btn-sm" onClick={add} disabled={!categories.some((c) => c !== 'adult')}>Add theme</button>
      </div>
      {theme && <ThemeMembers key={theme.id} theme={theme} categories={categories}
        update={(patch) => onChange(themes.map((t) => t.id === theme.id ? { ...t, ...patch } : t))} />}
    </fieldset>
  )
}

function ThemeMembers({ theme, categories, update }: {
  theme: PackTheme
  categories: string[]
  update: (patch: Partial<PackTheme>) => void
}) {
  const [kind, setKind] = useState<StickerKind>('static')
  const [query, setQuery] = useState('')
  const [offset, setOffset] = useState(0)
  const { category, sticker_ids: ids = [], reactions = [] } = theme
  const enabled = categories.includes(category) && category !== 'adult'
  const queryKey = JSON.stringify([category, kind, query, offset, enabled])
  const results = useAsync(async () => ({ key: queryKey, page: enabled
    ? await api.stickers.list({ status: 'published', rating: 'general', category, kind, excludeRecipe: 'motion', q: query, sort: 'quality' }, { offset, limit: PAGE })
    : { rows: [], total: 0 } }), [queryKey])
  const idsKey = ids.join(',')
  const members = useAsync(async () => ({ key: idsKey,
    rows: (await Promise.all(chunk(ids, 150).map((group) => api.stickers.byIds(group)))).flat() }), [idsKey])
  const current = results.data?.key === queryKey ? results.data.page : undefined
  const byId = new Map(members.data?.rows.map((s) => [s.id, s]))
  const activeMembers = ids.map((id) => byId.get(id)).filter((s): s is StickerRow => !!s && eligible(s) && s.category === category)
  const move = (index: number, delta: number) => {
    const ordered = [...ids]
    const [id] = ordered.splice(index, 1)
    ordered.splice(index + delta, 0, id)
    update({ sticker_ids: ordered })
  }
  return (
    <>
      <div className="form-row">
        <Field label="Title"><input className="input" value={theme.title} maxLength={80} onChange={(e) => update({ title: e.target.value })} /></Field>
        <Field label="Category" hint={ids.length ? 'Clear the selection to change category.' : undefined}>
          <select className="select" value={category} disabled={ids.length > 0} onChange={(e) => { update({ category: e.target.value }); setOffset(0) }}>
            {[...new Set([category, ...categories.filter((c) => c !== 'adult')])].map((c) => <option key={c} value={c}>{c.replace(/_/g, ' ')}</option>)}
          </select>
        </Field>
      </div>
      <Field label="Description"><input className="input" value={theme.description} maxLength={200} onChange={(e) => update({ description: e.target.value })} /></Field>
      {reactions.length > 0 && (
        <div>
          <h3>Reaction slots</h3>
          <p className="small muted">StickerDock fills these slots in order from published stickers in this category. Selected stickers get priority when they match a slot.</p>
          <ol className="small">
            {reactions.map((slot, index) => <li key={index}>{slot.join(' / ')}</li>)}
          </ol>
        </div>
      )}
      {!enabled && <p className="note note-warn">Enable this general category in Settings before adding stickers.</p>}
      {members.error && <ErrorNote error={members.error} onRetry={members.reload} />}
      {ids.length > 0 && <>
        <div className="row-between">
          <span className="small">{members.data?.key === idsKey
            ? `${activeMembers.filter((s) => s.kind === 'static').length} static · ${activeMembers.filter((s) => s.kind === 'animated').length} animated selected`
            : `${ids.length} selected`}</span>
          <button type="button" className="btn btn-sm" onClick={() => update({ sticker_ids: [] })}>Clear selection</button>
        </div>
        <ul className="people">
          {ids.map((id, index) => {
            const s = byId.get(id)
            const name = s ? label(s) : (members.loading ? 'Loading sticker' : 'Unavailable sticker')
            return <li key={id}>
              <span className="small">{name}{s && (!eligible(s) || s.category !== category ? ' · ineligible' : ` · ${s.kind}`)}</span>
              <span className="row">
                {reactions.length === 0 && <>
                  <button type="button" className="btn btn-sm" aria-label={`Move ${name} earlier`} disabled={index === 0} onClick={() => move(index, -1)}>↑</button>
                  <button type="button" className="btn btn-sm" aria-label={`Move ${name} later`} disabled={index === ids.length - 1} onClick={() => move(index, 1)}>↓</button>
                </>}
                <button type="button" className="btn btn-sm" aria-label={`Remove ${name}`} onClick={() => update({ sticker_ids: ids.filter((x) => x !== id) })}>Remove</button>
              </span>
            </li>
          })}
        </ul>
      </>}
      {enabled && <>
        <div className="form-row">
          <SearchBox value={query} placeholder="Find published stickers" onSearch={(text) => { setQuery(text); setOffset(0) }} />
          <Field label="Format"><select className="select" value={kind} onChange={(e) => { setKind(e.target.value as StickerKind); setOffset(0) }}>
            <option value="static">Static</option><option value="animated">Animated clips</option>
          </select></Field>
        </div>
        {results.error && <ErrorNote error={results.error} onRetry={results.reload} />}
        {results.loading && <Spinner label="Loading stickers…" />}
        {current && <>
          <ul className="people">
            {current.rows.filter(eligible).map((s) => <li key={s.id}>
              <span className="row small"><StickerImage src={api.stickers.publicUrl(s.file_path)} alt="" size={42} />{label(s)}</span>
              <button type="button" className="btn btn-sm" disabled={ids.includes(s.id)} onClick={() => update({ sticker_ids: [...ids, s.id] })} aria-label={`Add ${label(s)}`}>
                {ids.includes(s.id) ? 'Added' : 'Add'}
              </button>
            </li>)}
          </ul>
          {current.rows.every((s) => !eligible(s)) && <p className="small muted">No eligible stickers on this page.</p>}
          <Pager offset={offset} limit={PAGE} total={current.total} onPage={setOffset} />
        </>}
      </>}
    </>
  )
}

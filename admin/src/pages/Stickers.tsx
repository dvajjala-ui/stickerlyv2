import { useMemo, useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import { ORIGINS, RECIPES, REPORT_REASONS, STICKER_DETAILS, STICKER_STATUSES, type Rating, type Recipe, type Sticker, type StickerDetail, type StickerFilter, type StickerKind, type StickerPatch, type StickerRow, type StickerSort, type StickerStatus } from '../api/types'
import { BulkConfirm } from '../components/BulkConfirm'
import { EmojiInput, ChipsInput } from '../components/ChipsInput'
import { Drawer } from '../components/Drawer'
import { Icon } from '../components/Icon'
import { StartFresh } from '../components/StartFresh'
import { StickerImage } from '../components/Media'
import { GateScorePill, QualitySection } from '../components/Quality'
import { SearchBox } from '../components/SearchBox'
import { SenderBlock } from '../components/SenderBlock'
import { Empty, ErrorNote, Field, IssueList, Kv, Pager, Pill, Segmented, Spinner, StatusPill, Toggle } from '../components/ui'
import { canOfferAllMatching, collectAll, needsConfirm, planTakeDown, runTakeDown, takeDownConfirmText, takeDownReport } from '../lib/bulk'
import { planStickerPublish, planTotal, runStickerPublish, stickerConfirmText, stickerSummaryText, type StickerPublishPlan } from '../lib/bulkPublish'
import { checkEmojis } from '../lib/emoji'
import { fmtBytes, fmtDate, fmtDateTime, plural, safeHref, timeAgo } from '../lib/format'
import { keptPage, usePageFix } from '../lib/paging'
import { useSelection, useUrlState } from '../lib/params'
import { GradeBar } from '../components/GradeBar'
import { ORIGIN_LABEL, recipeLabel, reportReasonLabel } from '../lib/labels'
import { captionBy, hiddenForQuality, hiddenForSafety, reasonText, stickerWords, WORDS_LABEL, type StickerWords } from '../lib/reasons'
import { announceReportsChanged, categoryOptions, useReference } from '../lib/reference'
import { errorsOf, isPrivateClip, ratingBreaksPacks, stickerIssues, waBadge, type StickerLike } from '../lib/stickerRules'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

const PAGE = 60

/** Status filter. Draft and held only exist on older rows (owner decision 9 Dec 2026: no review rounds). */
const STATUS_OPTIONS: { value: StickerStatus; label: string }[] = [
  { value: 'published', label: 'Published' },
  { value: 'hidden', label: 'Hidden' },
  { value: 'rejected', label: 'Rejected' },
  { value: 'taken_down', label: 'Taken down' },
  { value: 'draft', label: 'Draft (old)' },
  { value: 'held', label: 'Held (old)' },
]

/** Older rows that can still be published from here. */
const isOldRow = (s: Pick<StickerRow, 'status'>) => s.status === 'draft' || s.status === 'held'

interface Notice {
  title: string
  items: { caption: string; reasons: string[] }[]
}

/** Rows a bulk action works on beyond the ticks on this page. Tied to the filter it was made under. */
interface Scope {
  key: string
  rows: StickerRow[]
  total: number
  truncated: boolean
  /** Only the stickers whose take down failed: they stay selected, on any page, for a retry. */
  failed?: boolean
}

export function WaBadge({ s }: { s: Pick<StickerRow, 'kind' | 'bytes'> }) {
  const b = waBadge(s)
  return (
    <span className={`wa ${b.ok ? 'wa-ok' : 'wa-bad'}`} title={b.detail}>
      WA {b.ok ? '✓' : '✕'} {b.label}
    </span>
  )
}

export function StickerBadges({ s }: { s: Pick<StickerRow, 'kind' | 'rating' | 'status' | 'ai_generated'> }) {
  return (
    <>
      <StatusPill status={s.status} />
      {s.kind === 'animated' && <Pill tone="info">Moving</Pill>}
      {s.rating === 'adult' && <Pill tone="danger">18+</Pill>}
    </>
  )
}

/** The plain-words reason a rejected sticker was blocked. */
function blockedReason(s: Pick<StickerRow, 'review_note'>): string {
  return reasonText(s.review_note) || 'No reason recorded'
}

// ------------------------------------------------------------------ drawer

const DETAIL_FIELDS: { key: StickerDetail; label: string; max: number; hint?: string }[] = [
  { key: 'film', label: 'Film or show', max: 60, hint: "The title only, never an actor's name." },
  { key: 'dialogue', label: 'Famous line', max: 100, hint: 'A short quote.' },
  { key: 'song', label: 'Song', max: 60, hint: 'The name, never the lyrics.' },
  { key: 'reaction', label: 'Reaction', max: 40 },
  { key: 'occasion', label: 'Occasion', max: 40 },
  { key: 'situation', label: 'When to send it', max: 160 },
  { key: 'picture_text', label: 'Words on the picture', max: 240 },
]
const DECADES = Array.from({ length: 12 }, (_, i) => `${1910 + i * 10}s`)
const DETAIL_PARAMS = [...STICKER_DETAILS, 'filmsure']

function StickerDrawer({ id, onClose, onChanged, onOpenSticker }: { id: string; onClose: () => void; onChanged: () => void; onOpenSticker: (id: string) => void }) {
  const toast = useToast()
  const ref = useReference()
  const [draft, setDraft] = useState<StickerPatch | null>(null)
  const [busy, setBusy] = useState(false)
  const [reason, setReason] = useState<string>('')
  const [confirmDown, setConfirmDown] = useState(false)
  const [loadedClip, setLoadedClip] = useState<string | null>(null)
  const [failedClip, setFailedClip] = useState<string | null>(null)
  // Edits belong to one sticker: switching (near-duplicate link) starts clean. A reload keeps them.
  const [draftFor, setDraftFor] = useState(id)
  if (draftFor !== id) {
    setDraftFor(id)
    setDraft(null)
    setConfirmDown(false)
  }
  const { data: last, error, loading, reload } = useAsync(async () => {
    const [s, packs] = await Promise.all([api.stickers.get(id), api.packs.forSticker(id)])
    return s ? { s, packs } : null
  }, [id])
  // While the next sticker loads, the previous one's data is still held: never show it or act on it.
  const data = last && last.s.id !== id ? undefined : last
  const locked = busy || loading

  const s = data?.s
  const privateClip = isPrivateClip(s?.file_path)
  // An older private clip (draft) is published from here once its animation has loaded, never in bulk.
  const clipRevision = s && privateClip && s.status === 'draft' ? `${s.file_path}:${s.updated_at}` : null
  const preview = useAsync(async () => {
    if (!s || !clipRevision) return null
    const urls = await api.sources.signedUrls([s.file_path])
    const url = urls[s.file_path]
    if (!url) throw new Error('The private clip file is unavailable')
    return { revision: clipRevision, url }
  }, [clipRevision])
  const previewUrl = preview.data?.revision === clipRevision && !preview.error ? preview.data?.url : undefined
  const form = s ? { caption: s.caption, tags: s.tags, emojis: s.emojis, category: s.category, rating: s.rating, ai_generated: s.ai_generated, review_note: s.review_note, ...Object.fromEntries(STICKER_DETAILS.map((key) => [key, s[key] ?? null])) as Pick<Sticker, StickerDetail>, ...draft } : null
  const dirty = !!draft && Object.keys(draft).length > 0
  const edit = (patch: StickerPatch) => setDraft((d) => ({ ...d, ...patch }))
  const merged: StickerLike | null = s && form ? { ...s, ...form, emojis: form.emojis ?? s.emojis, rating: form.rating ?? s.rating } : null
  const issues = merged ? stickerIssues(merged, { protectedNames: ref.protectedNames }) : []
  // For the clip shown here, the "open it" rule is met by this drawer; every other rule still blocks.
  const blockers = errorsOf(issues).filter((issue) => !(clipRevision && issue.code === 'clip_review'))
  const clipReady = !clipRevision || (!!previewUrl && loadedClip === clipRevision)
  const emojiCheck = checkEmojis(form?.emojis ?? [])

  const run = async (what: string, fn: () => Promise<unknown>) => {
    setBusy(true)
    try {
      await fn()
      setDraft(null) // saved (or superseded by the action); the reload shows the stored values
      toast(what)
      reload()
      onChanged()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  const save = () => run('Sticker saved', () => api.stickers.update(id, draft ?? {}))
  /** Older rows only: held ones through the guarded path, a private clip through approveClip, drafts by status. */
  const publish = () => {
    if (!s) return
    return run('Published', async () => {
      if (clipRevision) {
        await api.stickers.approveClip(s)
        return
      }
      if (dirty) await api.stickers.update(id, draft ?? {})
      if (s.status === 'held') {
        const out = await api.stickers.reviewHeld([id], 'approve')
        if (out.failed.length) throw new Error(out.failed[0].message)
        if (!out.done.length) throw new Error('No longer held (changed elsewhere), so it was left as it is')
        return
      }
      const changed = await api.stickers.setStatus([id], 'published')
      if (!changed.length) throw new Error('Not changed: it was changed elsewhere')
    })
  }
  const restore = () =>
    run('Restored · live again', async () => {
      const changed = await api.reports.restore('sticker', id)
      announceReportsChanged()
      if (!changed) throw new Error('No longer hidden, so nothing changed')
    })

  const credit = s?.credit
  const creditHref = safeHref(credit?.url ?? s?.source?.page_url ?? s?.source?.source_url)
  const ratingChangeInPacks = !!s && !!draft?.rating && draft.rating !== s.rating &&
    ratingBreaksPacks(draft.rating, data?.packs ?? [])
  const publishTitle = !ref.ready
    ? 'Loading publish rules…'
    : blockers[0]?.message ?? (clipRevision && dirty ? 'Save your edits first' : !clipReady ? 'Wait for the animation to load' : undefined)

  return (
    <Drawer
      title={s ? s.caption || 'Sticker' : 'Sticker'}
      onClose={onClose}
      footer={
        s &&
        s.status !== 'taken_down' && (
          <>
            <button
              className="btn btn-primary"
              disabled={!dirty || locked || !emojiCheck.ok || ratingChangeInPacks}
              title={ratingChangeInPacks ? 'Move it out of the differently-rated pack first (packs never mix 18+ and general)' : undefined}
              onClick={() => void save()}
            >
              Save
            </button>
            {isOldRow(s) && (
              <button
                className="btn btn-volt"
                disabled={locked || !ref.ready || blockers.length > 0 || !clipReady || (!!clipRevision && dirty)}
                title={publishTitle}
                onClick={() => void publish()}
              >
                Publish
              </button>
            )}
            {s.status === 'hidden' && (
              <button className="btn btn-volt" disabled={locked} onClick={() => void restore()} title="Live again for everyone; its open reports are dismissed">
                Restore
              </button>
            )}
          </>
        )
      }
    >
      {loading && !data && <Spinner label="Loading…" />}
      {error && <ErrorNote error={error} onRetry={reload} />}
      {data === null && !loading && <Empty title="Sticker not found" />}
      {s && form && (
        <div className="detail">
          <div className="sticker-hero">
            {privateClip ? (
              <div className="checker media-box" style={{ width: 220, height: 220 }}>
                {clipRevision && previewUrl && failedClip !== clipRevision
                  ? <img key={clipRevision} src={previewUrl} alt={s.caption ?? 'Private animated clip'}
                      onLoad={() => setLoadedClip(clipRevision)}
                      onError={() => { setLoadedClip(null); setFailedClip(clipRevision) }} />
                  : <span className="media-missing">Private clip</span>}
              </div>
            ) : <StickerImage key={s.file_path} src={api.stickers.publicUrl(s.file_path)} alt={s.caption ?? 'sticker'} size={220} />}
            <div className="stack-sm">
              <div className="pill-row">
                <StickerBadges s={s} />
                <WaBadge s={s} />
              </div>
              <div className="pill-row">
                {s.ai_generated ? <Pill tone="volt">AI-generated</Pill> : <Pill>as found</Pill>}
                {captionBy(s.quality_signals) === 'gpt' && <Pill tone="info">GPT caption</Pill>}
                <Pill>{recipeLabel(s.recipe)}</Pill>
                {s.origin && <Pill tone={s.origin === 'person' ? 'info' : undefined}>{ORIGIN_LABEL[s.origin]}</Pill>}
                {s.quality !== null && <Pill tone="ink">quality {s.quality}/10</Pill>}
                {s.rank !== null && (
                  <Pill tone="ink" title="Discover rank: 10 for words on it, 10 when the AI chose the picture, plus its sticker score out of 10">
                    rank {s.rank}/30
                  </Pill>
                )}
                {s.uses_7d > 0 && (
                  <Pill tone="info" title="Saves, WhatsApp adds and shares in the last 7 days, counted without knowing who">
                    {s.uses_7d} {s.uses_7d === 1 ? 'use' : 'uses'} this week
                  </Pill>
                )}
                <GateScorePill s={s} minScore={ref.minScore} />
              </div>
              <div className="muted small">
                {fmtBytes(s.bytes)} · made {timeAgo(s.created_at)}
                {s.published_at && <> · published {timeAgo(s.published_at)}</>}
              </div>
              {data.packs.length > 0 && (
                <div className="small">
                  In packs:{' '}
                  {data.packs.map((p, i) => (
                    <span key={p.id}>
                      {i > 0 && ', '}
                      <Link to={`/packs/${p.id}`}>{p.title}</Link>
                    </span>
                  ))}
                </div>
              )}
            </div>
          </div>

          {isOldRow(s) && (
            <div className="note note-warn">
              {s.status === 'held' ? 'Held by the old quality check.' : 'Draft from before stickers went live straight away.'} Nothing waits for a look
              any more: publish it or take it down.
              {clipRevision && ' This private clip can be published once its animation has loaded above.'}
            </div>
          )}
          {clipRevision && <>
            {preview.error && <ErrorNote error={preview.error} onRetry={preview.reload} />}
            {failedClip === clipRevision && <ErrorNote error={new Error('The animated preview did not load')}
              onRetry={() => { setFailedClip(null); preview.reload() }} />}
            {dirty && <p className="muted small">Save your edits before publishing this clip.</p>}
          </>}
          {s.status === 'rejected' && <div className="note note-danger">Blocked by the rules: {blockedReason(s)}.</div>}
          {s.status === 'hidden' && !hiddenForQuality(s.hidden_reason) && (
            <div className="note note-warn">
              Hidden from everyone after reports from different people. Restore it, or take it down below. Its reports are in{' '}
              <Link to="/reports">Reports</Link>.
            </div>
          )}
          {s.status === 'hidden' && hiddenForQuality(s.hidden_reason) && (
            <div className="note note-warn">
              {hiddenForSafety(s.hidden_reason)
                ? <>Hidden from everyone because it breaks a content rule: {hiddenForQuality(s.hidden_reason)}. Restore it only if
                  the check was wrong.</>
                : <>Hidden from everyone for quality, not by reports: {hiddenForQuality(s.hidden_reason)}. Nothing was deleted.
                  Restore it to make it live again.</>}
            </div>
          )}
          {s.status === 'taken_down' && <div className="note note-danger">Taken down{s.review_note ? `: ${s.review_note}` : ''}. Editing is turned off.</div>}
          {(isOldRow(s) || s.status === 'published') && (
            <IssueList issues={issues} empty={s.status === 'published' ? 'Live on Discover' : 'Ready to publish'} />
          )}

          <fieldset className="form" disabled={s.status === 'taken_down' || busy}>
            <Field label="Caption" hint="Shown under the sticker and used for search">
              <input className="input" value={form.caption ?? ''} maxLength={140} onChange={(e) => edit({ caption: e.target.value || null })} />
            </Field>
            <Field label="Emojis (1 to 3)" error={emojiCheck.ok ? null : emojiCheck.error} hint="WhatsApp uses these to suggest the sticker">
              <EmojiInput value={form.emojis ?? []} onChange={(emojis) => edit({ emojis })} />
            </Field>
            <Field label="Tags">
              <ChipsInput label="Tags" value={form.tags ?? []} onChange={(tags) => edit({ tags })} placeholder="office, monday, chai…" />
            </Field>
            <div className="form-row">
              <Field label="Category">
                <select className="select" value={form.category ?? ''} onChange={(e) => edit({ category: e.target.value })}>
                  {categoryOptions(ref.categories, s.category, form.category).map((c) => (
                    <option key={c} value={c}>
                      {c.replace(/_/g, ' ')}
                    </option>
                  ))}
                </select>
              </Field>
              <Field label="Rating">
                <Segmented<Rating>
                  label="Rating"
                  value={form.rating ?? 'general'}
                  options={[
                    { value: 'general', label: 'General' },
                    { value: 'adult', label: '18+' },
                  ]}
                  onChange={(rating) => edit({ rating })}
                />
              </Field>
            </div>
            {ratingChangeInPacks && <div className="note note-warn">This sticker is in a pack with the other rating; saving is blocked until it is moved out of that pack (packs never mix 18+ and general).</div>}
            {s.film !== undefined && (
              <details className="filters" open={STICKER_DETAILS.some((key) => !!s[key])}>
                <summary>Film and search details</summary>
                {DETAIL_FIELDS.map((f) => (
                  <Field key={f.key} label={f.label}
                    hint={f.key === 'film' && s.film && form.film === s.film && s.film_confidence != null ? `Read off the picture, ${Math.round(s.film_confidence * 100)}% sure. ${f.hint}` : f.hint}>
                    <input className="input" value={form[f.key] ?? ''} maxLength={f.max}
                      onChange={(e) => edit({ [f.key]: e.target.value || null, ...(f.key === 'film' ? { film_confidence: null } : {}) })} />
                  </Field>
                ))}
                <Field label="Decade">
                  <select className="select" value={form.era ?? ''} onChange={(e) => edit({ era: e.target.value || null })}>
                    <option value="">Not known</option>
                    {DECADES.map((d) => <option key={d} value={d}>{d}</option>)}
                  </select>
                </Field>
              </details>
            )}
            <Toggle checked={form.ai_generated ?? true} onChange={(ai_generated) => edit({ ai_generated })} label="Label as made with AI (Indian IT rules ask for it)" />
            <Field label="Note" hint="Why a sticker was blocked is written here">
              <input className="input" value={form.review_note ?? ''} onChange={(e) => edit({ review_note: e.target.value || null })} />
            </Field>
          </fieldset>

          <h3>Your grade</h3>
          <GradeBar stickerId={s.id} />

          <h3>Quality score</h3>
          <QualitySection s={s} minScore={ref.minScore} onOpenSticker={onOpenSticker} />

          <h3>Credit</h3>
          <Kv
            rows={[
              ['Site', credit?.site ?? s.source?.site ?? null],
              ['Link', creditHref ? <a key="link" href={creditHref} target="_blank" rel="noopener noreferrer" className="link-break">{creditHref}</a> : null],
              ['Author', credit?.author ?? s.source?.author ?? null],
              ['License', credit?.license ?? s.source?.license ?? null],
              ['Source', s.source_id ? <Link key="src" to={`/sources?id=${s.source_id}`}>Open the source picture</Link> : 'Original (no source)'],
            ]}
          />

          {s.origin === 'person' && (
            <>
              <h3>Sent in by</h3>
              <SenderBlock key={s.id} stickerId={s.id} />
            </>
          )}

          {s.status !== 'taken_down' && (
            <>
              <h3>Take down</h3>
              <div className="row">
                <select className="select" value={reason} onChange={(e) => { setReason(e.target.value); setConfirmDown(false) }} aria-label="Takedown reason">
                  <option value="">Choose a reason</option>
                  {REPORT_REASONS.map((r) => (
                    <option key={r} value={r}>
                      {reportReasonLabel(r)}
                    </option>
                  ))}
                </select>
                {confirmDown ? (
                  <BulkConfirm text="Remove it for everybody, for good?" label="Take down" danger busy={locked} onCancel={() => setConfirmDown(false)}
                    onConfirm={() => {
                      setConfirmDown(false)
                      void run('Taken down', async () => {
                        await api.takedowns.takeDown('sticker', id, `admin:${reason}`)
                        await api.takedowns.removeFiles()
                      })
                    }} />
                ) : (
                  <button className="btn btn-danger" disabled={locked || !reason} onClick={() => setConfirmDown(true)}>
                    <Icon name="shield" size={15} /> Take down
                  </button>
                )}
              </div>
              <p className="muted small">Removes it from Discover and every pack, and blocks the picture from being collected again.</p>
            </>
          )}

          <h3>File</h3>
          <Kv
            rows={[
              ['Stored file', <code key="path" className="hash">stickers/{s.file_path}</code>],
              ['Fingerprint', <code key="sha" className="hash">{s.sha256}</code>],
              ['Look-alike code', s.render_phash ? <code key="rph" className="hash">{s.render_phash}</code> : null],
              ['Created', fmtDateTime(s.created_at)],
              ['Published', fmtDateTime(s.published_at)],
            ]}
          />
        </div>
      )}
    </Drawer>
  )
}

// ------------------------------------------------------------------ page

export function Stickers() {
  const { params, get, num, set } = useUrlState()
  const toast = useToast()
  const ref = useReference()
  const [busy, setBusy] = useState(false)
  const [takedownReason, setTakedownReason] = useState<string>('')
  const [notice, setNotice] = useState<Notice | null>(null)
  // "Select all N matching" (every row the current filter matches, up to the cap) or, after a take down that partly
  // failed, only the stickers that failed.
  const [scope, setScope] = useState<Scope | null>(null)
  // A pending confirmation (publishing or taking down many at once), tied to the exact target it was asked for.
  const [pending, setPending] = useState<{ action: 'publish' | 'takedown'; key: string } | null>(null)

  const statusParam = get('status')
  const status = (STICKER_STATUSES as readonly string[]).includes(statusParam ?? '') ? (statusParam as StickerStatus) : undefined
  const filter: StickerFilter = useMemo(
    () => ({
      status,
      category: get('cat'),
      rating: get('rating') as Rating | undefined,
      kind: get('kind') as StickerKind | undefined,
      recipe: get('recipe') as Recipe | undefined,
      captionBy: (['gpt', 'ai'] as const).find((v) => v === get('by')),
      origin: ORIGINS.find((v) => v === get('origin')),
      words: (Object.keys(WORDS_LABEL) as StickerWords[]).find((v) => v === get('words')),
      details: Object.fromEntries(STICKER_DETAILS.map((key) => [key, get(key)])),
      filmSure: (['sure', 'unsure', 'none'] as const).find((v) => v === get('filmsure')),
      q: get('q'),
      sort: (get('sort') as StickerSort | undefined) ?? (status === 'published' ? 'published' : 'created'),
    }),
    [get, status],
  )
  const offset = num('offset') ?? 0
  const openId = get('id')
  const list = useAsync(() => keptPage(`stickers ${JSON.stringify(filter)}`, offset, PAGE, (req) => api.stickers.list(filter, req)), [JSON.stringify(filter), offset])
  const rows = useMemo(() => list.data?.rows ?? [], [list.data])
  const ids = useMemo(() => rows.map((r) => r.id), [rows])
  const sel = useSelection(ids)
  usePageFix(offset, PAGE, list, (o) => set({ offset: o || null }))
  const selectedRows = rows.filter((r) => sel.selected.has(r.id))
  const selKey = [...sel.selected].sort().join(',')
  const filterKey = JSON.stringify(filter)
  // A scope holds only under the same filter. "All matching" also needs the whole page still selected; "the failed
  // ones" needs the ticks on this page to still be exactly the failed ones (on whatever page is showing).
  const pageSelected = rows.length > 0 && sel.count === rows.length
  const failedIds = scope?.failed ? new Set(scope.rows.map((r) => r.id)) : null
  const holds = !!scope && scope.key === filterKey && (failedIds ? ids.every((id) => sel.selected.has(id) === failedIds.has(id)) : pageSelected)
  const matchAll = holds ? scope : null
  if (scope && !matchAll) setScope(null)
  // A row on this page is newer than the scope's copy of it (for example one taken down from its drawer since).
  const shown = new Map(rows.map((r) => [r.id, r]))
  /** What every bulk action works on: the scope's rows, or the selected ones on this page. */
  const target: StickerRow[] = matchAll ? matchAll.rows.map((r) => shown.get(r.id) ?? r) : selectedRows
  const targetKey = matchAll ? `${matchAll.failed ? 'failed' : 'all'}:${filterKey}:${matchAll.rows.length}` : selKey
  const confirming = pending?.key === targetKey ? pending.action : null
  // Any change of selection or filter cancels a pending confirm for good, so it can't come back by itself.
  if (pending && !confirming) setPending(null)
  const oldRows = target.filter(isOldRow)
  const hiddenRows = target.filter((r) => r.status === 'hidden')
  // Stickers already taken down are never sent again (take_down would record their fingerprints twice).
  const takeDownPlan = planTakeDown(target)

  const clearSelection = () => {
    setScope(null)
    sel.clear()
  }
  const finish = (msg: string, tone: 'ok' | 'error' = 'ok') => {
    toast(msg, tone)
    clearSelection()
    list.reload()
  }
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
  /** Older draft and held rows in the selection go live; everything else in it is left alone. */
  const publishPlan = (): StickerPublishPlan => planStickerPublish(oldRows, ref.protectedNames)
  const publishSelected = () =>
    bulk(async () => {
      setPending(null)
      const plan = publishPlan()
      const summary = await runStickerPublish(api.stickers, plan)
      setNotice(plan.skipped.length ? { title: `Not published (${plan.skipped.length})`, items: plan.skipped } : null)
      finish(stickerSummaryText(summary, plan), summary.failed ? 'error' : 'ok')
    })
  /** Hidden rows in the selection are restored one by one (restore_hidden also dismisses their open reports). */
  const restoreSelected = () =>
    bulk(async () => {
      let done = 0
      const missed: Notice['items'] = []
      for (const r of hiddenRows) {
        try {
          if (await api.reports.restore('sticker', r.id)) done++
          else missed.push({ caption: r.caption ?? r.id.slice(0, 8), reasons: ['No longer hidden, so nothing changed'] })
        } catch (e) {
          missed.push({ caption: r.caption ?? r.id.slice(0, 8), reasons: [toError(e).message] })
        }
      }
      announceReportsChanged()
      setNotice(missed.length ? { title: `Not restored (${missed.length})`, items: missed } : null)
      finish(missed.length ? `Restored ${done} of ${hiddenRows.length} (see list)` : `Restored ${done} · live again`, missed.length ? 'error' : 'ok')
    })
  /** Collects every row the filter matches (not just this page) for the bulk actions. */
  const selectAllMatching = () =>
    bulk(async () => {
      const all = await collectAll((o, limit) => api.stickers.list(filter, { offset: o, limit }))
      setScope({ key: filterKey, rows: all.rows, total: all.total, truncated: all.truncated })
    })
  const takeDownSelected = () =>
    bulk(async () => {
      setPending(null)
      const out = await runTakeDown(planTakeDown(target), (id) => api.takedowns.takeDown('sticker', id, `admin:${takedownReason}`))
      await api.takedowns.removeFiles()
      const failed = out.failed.map((f) => f.row)
      setNotice(failed.length ? { title: `Not taken down (${failed.length})`, items: out.failed.map((f) => ({ caption: f.row.caption ?? f.row.id.slice(0, 8), reasons: [f.message] })) } : null)
      list.reload() // whatever happened, show what is down now
      const report = takeDownReport(out)
      toast(report.message, report.tone)
      if (failed.length) {
        // Only the failed ones stay selected (on any page), with the reason, so a retry sends nothing else.
        sel.only(failed.map((r) => r.id))
        setScope({ key: filterKey, rows: failed, total: failed.length, truncated: false, failed: true })
        return
      }
      setTakedownReason('')
      clearSelection()
    })

  const detailsOn = DETAIL_PARAMS.some((k) => params.get(k))
  // The columns come with migration 20261224000005: without them there is nothing to filter on.
  const hasDetails = detailsOn || rows.some((r) => r.film !== undefined)
  const moreCount = ['cat', 'recipe', 'by', ...DETAIL_PARAMS].filter((k) => params.get(k)).length
  const activeFilters = ['status', 'cat', 'rating', 'kind', 'origin', 'words', 'recipe', 'by', 'q', ...DETAIL_PARAMS].filter((k) => params.get(k))
  const plan = confirming === 'publish' ? publishPlan() : null
  const clearFilters = () => set(Object.fromEntries(activeFilters.map((k) => [k, null])))

  return (
    <div className="page">
      <div className="page-head">
        <h1>Stickers</h1>
        <span className="muted">{list.data ? plural(list.data.total, 'sticker') : ''}</span>
        <div className="spacer" />
        {list.loading && <Spinner />}
        <Link to="/grade" className="btn btn-sm">
          <Icon name="star" size={14} /> Grade stickers
        </Link>
        {rows.length > 0 && sel.count === 0 && !matchAll && (
          <button className="btn btn-sm" onClick={sel.selectAll}>
            Select page
          </button>
        )}
      </div>

      <p className="muted small">
        Every sticker StickerDock made. They go live straight away; ones the content rules block stay rejected, with the reason.
      </p>

      <div className="toolbar">
        <SearchBox value={filter.q ?? ''} onSearch={(q) => set({ q })} placeholder="Search captions, tags, emojis…" />
        <label className="filter">
          <span>Status</span>
          <select className="select" value={status ?? ''} onChange={(e) => set({ status: e.target.value, sort: null })}>
            <option value="">Any</option>
            {STATUS_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </select>
        </label>
        <label className="filter">
          <span>Rating</span>
          <select className="select" value={filter.rating ?? ''} onChange={(e) => set({ rating: e.target.value })}>
            <option value="">Any</option>
            <option value="general">General</option>
            <option value="adult">18+</option>
          </select>
        </label>
        <label className="filter">
          <span>Still or moving</span>
          <select className="select" value={filter.kind ?? ''} onChange={(e) => set({ kind: e.target.value })}>
            <option value="">Any</option>
            <option value="static">Still</option>
            <option value="animated">Moving</option>
          </select>
        </label>
        <label className="filter">
          <span>Where from</span>
          <select className="select" value={filter.origin ?? ''} onChange={(e) => set({ origin: e.target.value })}>
            <option value="">Any</option>
            {ORIGINS.map((o) => <option key={o} value={o}>{ORIGIN_LABEL[o]}</option>)}
          </select>
        </label>
        <label className="filter">
          <span>Words</span>
          <select className="select" value={filter.words ?? ''} onChange={(e) => set({ words: e.target.value })}>
            <option value="">Any</option>
            {Object.entries(WORDS_LABEL).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
        </label>
        <label className="filter">
          <span>Sort</span>
          <select className="select" value={filter.sort} onChange={(e) => set({ sort: e.target.value })}>
            <option value="created">Newest</option>
            <option value="published">Recently published</option>
            <option value="rank">Discover rank</option>
            <option value="quality">Quality</option>
            <option value="score">Lowest score first</option>
            <option value="size">File size</option>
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
          <label className="filter">
            <span>Recipe</span>
            <select className="select" value={filter.recipe ?? ''} onChange={(e) => set({ recipe: e.target.value })}>
              <option value="">Any</option>
              {RECIPES.map((r) => (
                <option key={r} value={r}>
                  {recipeLabel(r)}
                </option>
              ))}
            </select>
          </label>
          <label className="filter">
            <span>Caption by</span>
            <select className="select" value={filter.captionBy ?? ''} onChange={(e) => set({ by: e.target.value })}>
              <option value="">Anyone</option>
              <option value="gpt">GPT</option>
              <option value="ai">StickerDock AI</option>
            </select>
          </label>
          <label className="filter">
            <span>Category</span>
            <select className="select" value={filter.category ?? ''} onChange={(e) => set({ cat: e.target.value })}>
              <option value="">Any</option>
              {categoryOptions(ref.categories, filter.category).map((c) => (
                <option key={c} value={c}>
                  {c.replace(/_/g, ' ')}
                </option>
              ))}
            </select>
          </label>
          {hasDetails && (
            <>
              <label className="filter">
                <span>Film</span>
                <select className="select" value={filter.filmSure ?? ''} onChange={(e) => set({ filmsure: e.target.value })}>
                  <option value="">Any</option>
                  <option value="sure">Named and certain</option>
                  <option value="unsure">Named but unsure</option>
                  <option value="none">No film</option>
                </select>
              </label>
              <label className="filter">
                <span>Decade</span>
                <select className="select" value={filter.details?.era ?? ''} onChange={(e) => set({ era: e.target.value })}>
                  <option value="">Any</option>
                  {DECADES.map((d) => <option key={d} value={d}>{d}</option>)}
                </select>
              </label>
              {DETAIL_FIELDS.map((f) => (
                <SearchBox key={f.key} value={filter.details?.[f.key] ?? ''} onSearch={(v) => set({ [f.key]: v })} placeholder={f.label} />
              ))}
            </>
          )}
        </div>
      </details>

      {notice && (
        <div className="note note-warn note-block" role="status">
          <div className="row-between">
            <strong>{notice.title}</strong>
            <button className="btn-link" onClick={() => setNotice(null)}>
              Dismiss
            </button>
          </div>
          <ul>
            {notice.items.map((s, i) => (
              <li key={i}>
                <strong>{s.caption}</strong>: {s.reasons.join('; ')}
              </li>
            ))}
          </ul>
        </div>
      )}
      {list.error && <ErrorNote error={list.error} onRetry={list.reload} />}
      {list.loading && !list.data && <Spinner label="Loading stickers…" />}
      {list.data && rows.length === 0 && offset === 0 && (
        <Empty title="No stickers here">
          {activeFilters.length > 0 ? <button className="btn btn-sm" onClick={clearFilters}>Clear filters</button> : 'Stickers appear after the next automatic run.'}
        </Empty>
      )}

      <div className="tiles tiles-stickers">
        {rows.map((r) => {
          const selected = sel.selected.has(r.id)
          return (
            <article key={r.id} className={`tile ${selected ? 'is-selected' : ''}`}>
              <div className="tile-media">
                {isPrivateClip(r.file_path) ? <span className="media-missing">Private clip</span>
                  : <StickerImage src={api.stickers.publicUrl(r.file_path)} alt={r.caption ?? 'sticker'} />}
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
                <button type="button" className="tile-title tile-open" title={r.caption ?? ''} onClick={() => set({ id: r.id })}>
                  {r.caption || <span className="faint">No caption</span>}
                </button>
                <div className="tile-sub">
                  <span>{recipeLabel(r.recipe)}</span>
                  <span title={fmtDateTime(r.created_at)}>{fmtDate(r.created_at)}</span>
                </div>
                <div className="tile-flags">
                  <span className={r.rating === 'adult' ? 'flag-danger' : undefined}>{r.rating === 'adult' ? '18+' : 'General'}</span>
                  <span>{r.kind === 'animated' ? 'Moving' : 'Still'}</span>
                  <span>{WORDS_LABEL[stickerWords(r)]}</span>
                  {captionBy(r.quality_signals) === 'gpt' && <span>GPT caption</span>}
                </div>
                {r.status === 'rejected' && <div className="tile-reasons" title={blockedReason(r)}>{blockedReason(r)}</div>}
                {r.status === 'hidden' && hiddenForQuality(r.hidden_reason) && (
                  <div className="tile-reasons" title={hiddenForQuality(r.hidden_reason)}>{hiddenForQuality(r.hidden_reason)}</div>
                )}
              </div>
            </article>
          )
        })}
      </div>

      {list.data && <Pager offset={offset} limit={PAGE} total={list.data.total} onPage={(o) => set({ offset: o || null })} />}

      <StartFresh onDone={list.reload} />

      {(sel.count > 0 || matchAll) && (
        <div className="bulkbar" role="region" aria-label="Selection actions">
          <span>
            <strong>{target.length}</strong> selected
            {matchAll?.failed && <span className="faint"> · the ones that failed</span>}
            {matchAll && !matchAll.failed && <span className="faint"> · all {matchAll.total} matching{matchAll.truncated ? `, first ${matchAll.rows.length} only` : ''}</span>}
          </span>
          <button className="btn btn-sm" onClick={sel.selectAll}>
            Select page
          </button>
          {!matchAll && canOfferAllMatching(sel.count, rows.length, list.data?.total ?? 0) && (
            <button className="btn btn-sm" disabled={busy} onClick={() => void selectAllMatching()}>
              Select all {list.data?.total} matching
            </button>
          )}
          <div className="spacer" />
          {plan ? (
            <BulkConfirm
              text={stickerConfirmText(plan)}
              label={`Publish ${planTotal(plan)}`}
              busy={busy}
              onConfirm={() => void publishSelected()}
              onCancel={() => setPending(null)}
            />
          ) : confirming === 'takedown' ? (
            <BulkConfirm
              text={takeDownConfirmText(takeDownPlan, takedownReason)}
              label={`Take down ${takeDownPlan.send.length}`}
              danger
              busy={busy}
              onConfirm={() => void takeDownSelected()}
              onCancel={() => setPending(null)}
            />
          ) : (
            <>
              {oldRows.length > 0 && (
                <button
                  className="btn btn-sm btn-volt"
                  disabled={busy || !ref.ready}
                  title="Publishes the older draft and held stickers in the selection; the rest stay as they are"
                  onClick={() => (needsConfirm('publish', planTotal(publishPlan())) ? setPending({ action: 'publish', key: targetKey }) : void publishSelected())}
                >
                  Publish {oldRows.length}
                </button>
              )}
              {hiddenRows.length > 0 && (
                <button className="btn btn-sm btn-volt" disabled={busy} onClick={() => void restoreSelected()} title="Live again for everyone; their open reports are dismissed">
                  Restore {hiddenRows.length}
                </button>
              )}
              <select className="select select-sm" value={takedownReason} onChange={(e) => setTakedownReason(e.target.value)} aria-label="Takedown reason">
                <option value="">Take down…</option>
                {REPORT_REASONS.map((r) => (
                  <option key={r} value={r}>
                    Reason: {reportReasonLabel(r)}
                  </option>
                ))}
              </select>
              {takedownReason && (
                <button
                  className="btn btn-sm btn-danger"
                  disabled={busy || takeDownPlan.send.length === 0}
                  title={takeDownPlan.skipped.length ? `${takeDownPlan.skipped.length} already taken down, so skipped` : undefined}
                  onClick={() => (needsConfirm('takedown', takeDownPlan.send.length) ? setPending({ action: 'takedown', key: targetKey }) : void takeDownSelected())}
                >
                  Take down {takeDownPlan.send.length}
                </button>
              )}
            </>
          )}
          <button className="btn-icon" onClick={clearSelection} aria-label="Clear selection">
            <Icon name="x" />
          </button>
        </div>
      )}

      {openId && <StickerDrawer id={openId} onClose={() => set({ id: null })} onChanged={list.reload} onOpenSticker={(other) => set({ id: other })} />}
    </div>
  )
}

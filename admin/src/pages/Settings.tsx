import { useState, type FormEvent, type ReactNode } from 'react'
import { api } from '../api'
import { type ArtSetting, type Budgets, type CategoriesSetting, type FilmSetting, type GaaliCaptions, type Iso, type PacksSetting, type PolicyChoice, type ProtectedPerson, type PublishPolicy, type QualityGate, type RecipesSetting, type ScreeningSetting, type SettingKey, type SettingValues, type SettingsBundle, type StickerFitSetting, type Switches } from '../api/types'
import { Icon } from '../components/Icon'
import { PackThemesEditor } from '../components/PackThemesEditor'
import { ErrorNote, Field, Pill, Segmented, Spinner, Toggle } from '../components/ui'
import { fmtDateTime } from '../lib/format'
import { categoriesError, categoriesPayload, categoryRows } from '../lib/generationScope'
import { PACK_MAX, PACK_MIN } from '../lib/packRules'
import { judgeRange, qualityGateError } from '../lib/quality'
import { invalidateReference } from '../lib/reference'
import { AUTO_HIDE_MAX, WEEKLY_MIN_FLOOR, artError, filmError, moderationError, packsError, stickerFitError } from '../lib/settingsRules'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

function useSection<K extends SettingKey>(key: K, initial: SettingValues[K], updatedAt: Iso | undefined) {
  const toast = useToast()
  const [value, setValue] = useState<SettingValues[K]>(initial)
  const [saved, setSaved] = useState<SettingValues[K]>(initial)
  const [at, setAt] = useState(updatedAt)
  const [busy, setBusy] = useState(false)
  const dirty = JSON.stringify(value) !== JSON.stringify(saved)
  const save = async (next = value) => {
    setBusy(true)
    try {
      const version = key === 'pack_themes' || key === 'recipes' || key === 'create_focus' || key === 'sticker_fit' || key === 'film' || key === 'art' ? at ?? null : undefined
      const when = await api.settings.save(key, next, version)
      if (next !== value) setValue(next)
      setSaved(next)
      setAt(when)
      invalidateReference()
      // The database reads the moderation row itself; every other row is read by the worker.
      toast(key === 'moderation' ? 'Saved. It counts from the next report' : 'Saved. It counts from the next automatic run')
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  return { value, setValue, dirty, busy, save, at, reset: () => setValue(saved) }
}

function Card({ title, sub, at, dirty, busy, onSave, onReset, invalid, children }: {
  title: string
  sub: ReactNode
  at?: Iso
  dirty: boolean
  busy: boolean
  onSave: () => void
  onReset: () => void
  invalid?: string | null
  children: ReactNode
}) {
  return (
    <section className="card form" aria-label={title}>
      <div className="row-between">
        <h2>{title}</h2>
        <span className="muted small">{at ? `Saved ${fmtDateTime(at)}` : 'Default values'}</span>
      </div>
      <p className="muted small">{sub}</p>
      {children}
      {invalid && <div className="note note-danger">{invalid}</div>}
      <div className="row">
        <button className="btn btn-primary" disabled={!dirty || busy || !!invalid} onClick={onSave}>
          Save
        </button>
        {dirty && (
          <button className="btn btn-ghost" disabled={busy} onClick={onReset}>
            Undo changes
          </button>
        )}
      </div>
    </section>
  )
}

/** A whole-number input (inside a Field label) that keeps an empty entry as NaN, so validation catches it. */
function WholeInput({ value, min, max, onChange }: { value: number; min: number; max: number; onChange: (v: number) => void }) {
  return (
    <input
      className="input input-num"
      type="number"
      min={min}
      max={max}
      step={1}
      inputMode="numeric"
      value={Number.isFinite(value) ? value : ''}
      onChange={(e) => onChange(e.target.value.trim() === '' ? Number.NaN : Number(e.target.value))}
    />
  )
}

const POLICY_OPTIONS: { value: PolicyChoice; label: string }[] = [
  { value: 'publish', label: 'Publish' },
  { value: 'block', label: 'Never' },
]

function PolicyCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('publish_policy', s.publish_policy, s.updated_at.publish_policy)
  const v = sec.value
  const set = (patch: Partial<PublishPolicy>) => sec.setValue({ ...v, ...patch })
  return (
    <Card
      title="Publishing"
      sub="StickerDock publishes every sticker straight away. Its fixed rules still block explicit content, hate, graphic violence, court-protected people, sexualised real people and children in adult content."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
    >
      <Toggle checked={v.adult_lane} onChange={(adult_lane) => set({ adult_lane })} label="18+ lane on (adult humour, clothed art, only for people who say they are 18 or older)" />
      <Field label="Gaali in our own 18+ captions" hint="Does not change collected pictures.">
        <select className="select" value={v.gaali_captions} onChange={(e) => set({ gaali_captions: e.target.value as GaaliCaptions })}>
          <option value="masked">Masked and short (chu***a, MC)</option>
          <option value="short">Short forms only (MC, BC)</option>
          <option value="off">None</option>
        </select>
      </Field>
      <Field label="Celebrities" hint="Famous people who are not on the protected list. Never blocks every sticker with one.">
        <Segmented<PolicyChoice> label="Celebrities" value={v.celebrities} onChange={(celebrities) => set({ celebrities })} options={POLICY_OPTIONS} />
      </Field>
      <Field label="Politics" hint="Politicians, parties and elections, even when no face is recognised. Never blocks every sticker about them.">
        <Segmented<PolicyChoice> label="Politics" value={v.politics} onChange={(politics) => set({ politics })} options={POLICY_OPTIONS} />
      </Field>
    </Card>
  )
}

function ModerationCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('moderation', s.moderation, s.updated_at.moderation)
  const v = sec.value
  return (
    <Card
      title="Reports"
      sub="People can report a sticker or pack in the app and on the website. One report about sexual content or a child hides it at once. A report you don't look at within 24 hours hides it too. So do enough reports from different people. You restore it or take it down in Reports."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
      invalid={moderationError(v)}
    >
      <Field label="Hide after N reports" hint="Reports from different people. Default 3. 0 turns off only this rule.">
        <WholeInput value={v.auto_hide_reports} min={0} max={AUTO_HIDE_MAX} onChange={(auto_hide_reports) => sec.setValue({ ...v, auto_hide_reports })} />
      </Field>
    </Card>
  )
}

function PacksCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('packs', s.packs, s.updated_at.packs)
  const v = sec.value
  const set = (patch: Partial<PacksSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card
      title="Packs"
      sub="StickerDock builds packs from similar stickers. A building pack goes public once it has enough stickers."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
      invalid={packsError(v)}
    >
      <div className="form-grid">
        <Field label="Make a pack public at" hint="Stickers. Default 12.">
          <WholeInput value={v.publish_at} min={PACK_MIN} max={PACK_MAX} onChange={(publish_at) => set({ publish_at })} />
        </Field>
        <Field label="Most stickers in a pack" hint={`Default 15. WhatsApp allows ${PACK_MIN} to ${PACK_MAX}.`}>
          <WholeInput value={v.max_size} min={PACK_MIN} max={PACK_MAX} onChange={(max_size) => set({ max_size })} />
        </Field>
      </div>
      <Toggle checked={v.weekly} onChange={(weekly) => set({ weekly })} label="Weekly release" />
      <p className="muted small">Once a week, also make public every building pack that has at least the smallest weekly pack. Off by default.</p>
      <Field label="Smallest weekly pack" hint={`Stickers. Default 6, at least ${WEEKLY_MIN_FLOOR}.`}>
        <WholeInput value={v.weekly_min} min={WEEKLY_MIN_FLOOR} max={PACK_MAX} onChange={(weekly_min) => set({ weekly_min })} />
      </Field>
    </Card>
  )
}

function QualityCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('quality_gate', s.quality_gate, s.updated_at.quality_gate)
  const v = sec.value
  const set = (patch: Partial<QualityGate>) => sec.setValue({ ...v, ...patch })
  const range = judgeRange(v)
  return (
    <Card
      title="Quality score"
      sub="StickerDock scores every sticker from 0 to 100 (blur, tiny subject, caption contrast, near duplicates, animation timing). The score never holds a sticker back; it shows on each sticker in Stickers."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
      invalid={qualityGateError(v)}
    >
      <Toggle checked={v.enabled} onChange={(enabled) => set({ enabled })} label="Quality check" />
      <p className="muted small">
        {v.enabled ? 'On: the second AI check below may run.' : 'Off: scores are still recorded and the second AI check never runs.'}
      </p>
      <Field label="Low score line (0 to 100)" hint="Scores below this show as low, and the second AI check looks at stickers near it. Default 60.">
        <WholeInput value={v.min_score} min={0} max={100} onChange={(min_score) => set({ min_score })} />
      </Field>
      <Toggle checked={v.vision_judge} onChange={(vision_judge) => set({ vision_judge })} label="Ask a second AI check about borderline stickers" />
      <p className={v.vision_judge ? 'note note-warn' : 'muted small'}>
        Each check uses one of the {s.budgets.vision_per_day} pictures the AI can read a day (see Daily limits). Keep it off on the free plan.
      </p>
      <Field
        label="How close to the line (0 to 100)"
        hint={
          v.judge_band === 0
            ? 'At 0 the second AI check never runs.'
            : range
              ? `With the check on, it sees stickers scoring ${range[0]} to ${range[1]} with no serious problem (100 covers all of them).`
              : 'Stickers scoring within this many points of the low score line, with no serious problem, get the check.'
        }
      >
        <WholeInput value={v.judge_band} min={0} max={100} onChange={(judge_band) => set({ judge_band })} />
      </Field>
    </Card>
  )
}

function BudgetsCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('budgets', s.budgets, s.updated_at.budgets)
  const v = sec.value
  const fields: { key: keyof Budgets; label: string; hint: string }[] = [
    { key: 'vision_per_day', label: 'Pictures read per day', hint: 'AI that looks at pictures' },
    { key: 'text_per_day', label: 'Writing requests per day', hint: 'Captions, checks, pack titles, trends' },
    { key: 'max_new_stickers_per_day', label: 'New stickers per day', hint: 'Never more than this' },
  ]
  const invalid = fields.some((f) => !Number.isInteger(v[f.key]) || v[f.key] < 0) ? 'Limits must be whole numbers, 0 or more' : null
  return (
    <Card title="Daily limits" sub="Daily limits, reset at midnight IST. The Overview compares today's usage against these." at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset} invalid={invalid}>
      <div className="form-grid">
        {fields.map((f) => (
          <Field key={f.key} label={f.label} hint={f.hint}>
            <input className="input input-num" type="number" min={0} step={1} value={v[f.key]} onChange={(e) => sec.setValue({ ...v, [f.key]: e.target.value === '' ? 0 : Number(e.target.value) })} />
          </Field>
        ))}
      </div>
    </Card>
  )
}

function CategoriesCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('categories', s.categories, s.updated_at.categories)
  const [custom, setCustom] = useState('')
  const enabled = sec.value.enabled
  // Catalog order first, then anything else stored (custom categories) so it stays visible.
  const known = categoryRows(s.categories.enabled, enabled)
  const setEnabled = (list: string[]) => sec.setValue(categoriesPayload(list) satisfies CategoriesSetting)
  const toggle = (c: string, on: boolean) => setEnabled(on ? [...enabled, c] : enabled.filter((x) => x !== c))
  const addCustom = (e: FormEvent) => {
    e.preventDefault()
    const c = custom.trim().toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '')
    if (c && !enabled.includes(c)) setEnabled([...enabled, c])
    setCustom('')
  }
  return (
    <Card title="Categories" sub="What StickerDock may make and the app may show. Disabling one hides it from new stickers; existing stickers keep theirs." at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset} invalid={categoriesError(enabled)}>
      <p className="muted small">With “animals” off, plain animal pictures are rejected at creation.</p>
      <div className="check-grid">
        {known.map((c) => (
          <label key={c} className={`check ${enabled.includes(c) ? 'is-on' : ''}`}>
            <input type="checkbox" checked={enabled.includes(c)} onChange={(e) => toggle(c, e.target.checked)} />
            {c.replace(/_/g, ' ')}
            {c === 'adult' && <span className="faint small"> (18+)</span>}
          </label>
        ))}
      </div>
      <form className="row" onSubmit={addCustom}>
        <input className="input" value={custom} onChange={(e) => setCustom(e.target.value)} placeholder="New category, e.g. cricket" aria-label="New category" />
        <button className="btn btn-sm" disabled={!custom.trim()}>
          <Icon name="plus" size={14} /> Add
        </button>
      </form>
    </Card>
  )
}

function PackThemesCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('pack_themes', s.pack_themes, s.updated_at.pack_themes)
  return (
    <Card title="Themed packs"
      sub="Build separate static and animated packs from selected stickers or from published stickers that match a theme’s reaction slots."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
      invalid={sec.value.some((theme) => !theme.title.trim()) ? 'Give every theme a title' : null}>
      <PackThemesEditor themes={sec.value} categories={s.categories.enabled} onChange={sec.setValue} disabled={sec.busy} />
    </Card>
  )
}

function CreateFocusCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('create_focus', s.create_focus, s.updated_at.create_focus)
  const topic = sec.value.topic.trim()
  return (
    <Card title="Focused sticker creation"
      sub="Limit scheduled creation by format, exact topic hint, or both. Clear the topic and select Any to resume the full queue."
      at={sec.at} dirty={sec.dirty} busy={sec.busy}
      onSave={() => void sec.save({ ...sec.value, topic })} onReset={sec.reset}
      invalid={[...topic].length > 120 ? 'Enter a topic hint of 120 characters or fewer' : null}>
      <Field label="Topic hint">
        <input className="input" value={sec.value.topic} disabled={sec.busy}
          onChange={(e) => sec.setValue({ ...sec.value, topic: e.target.value })} />
      </Field>
      <Field label="Output format">
        <Segmented
          label="Output format"
          value={sec.value.format ?? 'any'}
          options={[
            { value: 'any', label: 'Any' },
            { value: 'static', label: 'Static' },
            { value: 'animated', label: 'Animated clips' },
          ]}
          onChange={(format) => sec.setValue({ ...sec.value, format })}
        />
      </Field>
      <Toggle checked={sec.value.gaps === true} disabled={sec.busy}
        label="Fill missing theme reactions first"
        onChange={(gaps) => sec.setValue({ ...sec.value, gaps: gaps || undefined })} />
      <p className="muted small">
        Before the usual queue, makes analysed pictures whose own reading names a reaction a curated pack theme still
        lacks (general lane, the theme&apos;s category, nothing from an 18+ topic). Every picture still passes every check.
      </p>
    </Card>
  )
}

function ScreeningCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('screening', s.screening, s.updated_at.screening)
  const v = sec.value
  const set = (patch: Partial<ScreeningSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card title="Collection filters"
      sub="The non-safety checks that drop a collected picture before it is analysed. Turn one off to let those pictures through instead. Takedowns and the content rules (nudity, minors, slurs, protected people) always run. These switches never change them."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}>
      <Toggle checked={v.scan} disabled={sec.busy} label="Scan collected images"
        onChange={(scan) => set({ scan })} />
      <p className={v.scan ? 'muted small' : 'note note-warn'}>
        {v.scan
          ? 'On: each collected picture is checked below before analysis.'
          : 'Off: every collected picture goes straight to analysis. Takedowns and the content rules still apply.'}
      </p>
      <Toggle checked={v.duplicates} disabled={sec.busy || !v.scan} label="Drop a near-duplicate of a picture already collected"
        onChange={(duplicates) => set({ duplicates })} />
      <Toggle checked={v.quality} disabled={sec.busy || !v.scan} label="Drop a picture too small, too long or thin, or blank"
        onChange={(quality) => set({ quality })} />
      <Toggle checked={v.motion} disabled={sec.busy || !v.scan} label="Drop a GIF or video clip that does not move"
        onChange={(motion) => set({ motion })} />
    </Card>
  )
}

function StickerFitCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('sticker_fit', s.sticker_fit, s.updated_at.sticker_fit)
  const v = sec.value
  const set = (patch: Partial<StickerFitSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card title="What makes a good sticker"
      sub="Checked before a picture becomes a sticker. One that fails is kept with its analysis and not published."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}
      invalid={stickerFitError(v)}>
      <Toggle checked={v.enabled} disabled={sec.busy} label="Only make stickers from pictures that pass"
        onChange={(enabled) => set({ enabled })} />
      {!v.enabled && <p className="note note-warn">Off: every safe picture becomes a sticker, weak ones too.</p>}
      <div className="form-grid">
        <Field label="Lowest sticker score" hint="0 to 10, from the AI that looks at the picture. Default 5.">
          <WholeInput value={v.min_score} min={0} max={10} onChange={(min_score) => set({ min_score })} />
        </Field>
        <Field label="Lowest score for stock photos" hint="Openverse and Wikimedia photos. Default 8.">
          <WholeInput value={v.stock_min_score} min={0} max={10} onChange={(stock_min_score) => set({ stock_min_score })} />
        </Field>
        <Field label="Most words on the picture" hint="Default 12.">
          <WholeInput value={v.max_words} min={1} max={200} onChange={(max_words) => set({ max_words })} />
        </Field>
        <Field label="Smallest readable letters" hint="Height in pixels at chat size. Default 5. 0 lets tiny text through.">
          <WholeInput value={v.min_letters} min={0} max={20} onChange={(min_letters) => set({ min_letters })} />
        </Field>
      </div>
    </Card>
  )
}

function FilmCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('film', s.film, s.updated_at.film)
  const v = sec.value
  const set = (patch: Partial<FilmSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card title="Films, songs and famous lines"
      sub="What StickerDock reads off a picture and keeps with the sticker, so people can search for it. Actors are never named."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset} invalid={filmError(v)}>
      <Toggle checked={v.fields} disabled={sec.busy || !sec.at} label="Keep film, song and line details on stickers" onChange={(fields) => set({ fields })} />
      {!sec.at && <p className="note note-warn">These cannot be switched on yet: the database needs an update.</p>}
      <Toggle checked={v.wikidata} disabled={sec.busy || !sec.at} label="Check film titles on Wikidata" onChange={(wikidata) => set({ wikidata })} />
      <Toggle checked={v.packs} disabled={sec.busy || !sec.at} label="Make packs of one film" onChange={(packs) => set({ packs })} />
      <Field label="How sure the reader must be (percent)" hint="50 to 100. Default 80. Less sure answers are left out.">
        <WholeInput value={Math.round(v.min_confidence * 100)} min={50} max={100} onChange={(n) => set({ min_confidence: n / 100 })} />
      </Field>
    </Card>
  )
}

function ArtCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('art', s.art, s.updated_at.art)
  const v = sec.value
  const set = (patch: Partial<ArtSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card title="Drawn stickers"
      sub="Sticker art from the image model. Needs the Cloudflare account to be set up. Drawn stickers are labelled as made with AI."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset} invalid={artError(v)}>
      <Toggle checked={v.restyle} disabled={sec.busy} label="Redraw collected pictures as sticker art" onChange={(restyle) => set({ restyle })} />
      <p className={v.restyle ? 'note note-warn' : 'muted small'}>Only for pictures you hold the rights to. The image model&apos;s terms ask for that.</p>
      <Toggle checked={v.trending} disabled={sec.busy} label="Draw invented characters for trends and occasions" onChange={(trending) => set({ trending })} />
      <div className="form-grid">
        <Field label="Pictures drawn per day" hint="Both kinds together, 0 to 90. Default 10.">
          <WholeInput value={v.per_day} min={0} max={90} onChange={(per_day) => set({ per_day })} />
        </Field>
        <Field label="Free drawing allowance to use per day" hint="Out of 10000 free points. Default 5000. One picture takes about 110.">
          <WholeInput value={v.neurons_per_day} min={0} max={10_000} onChange={(neurons_per_day) => set({ neurons_per_day })} />
        </Field>
      </div>
    </Card>
  )
}

function AnimatedRecipesCard({ s }: { s: SettingsBundle }) {
  const sec = useSection('recipes', s.recipes, s.updated_at.recipes)
  const v = sec.value
  // Other stored keys (the retired clip_review) ride along unchanged.
  const set = (patch: Partial<RecipesSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card title="Sticker recipes"
      sub="Which kinds of sticker StickerDock makes. The fixed content rules apply either way."
      at={sec.at} dirty={sec.dirty} busy={sec.busy} onSave={() => void sec.save()} onReset={sec.reset}>
      <Toggle checked={v.clip} disabled={sec.busy} label="Moving stickers from GIFs and video clips"
        onChange={(clip) => set({ clip })} />
      <Toggle checked={v.motion} disabled={sec.busy} label="Still-image effects (pop, shake, zoom)"
        onChange={(motion) => set({ motion })} />
      <p className="muted small">Off by default: these effects were paused for looking cheap.</p>
      <Toggle checked={v.cutout_default === true} disabled={sec.busy} label="Cut out single faces and characters with a white outline"
        onChange={(cutout_default) => set({ cutout_default })} />
      <p className="muted small">Off by default. When on, a reaction face, cartoon, animal or baby picture is cut out like a Sticker.ly sticker instead of sitting on a card; if no clean cut-out comes out, the card is used.</p>
    </Card>
  )
}

const SWITCHES: { key: keyof Switches; label: string; does: string }[] = [
  { key: 'metadata', label: 'Extra picture details', does: 'A second AI reads collected pictures and adds search words, mood and film names.' },
  { key: 'embeddings', label: 'Compare captions by meaning', does: 'Finds captions that say nearly the same thing.' },
  { key: 'editor', label: 'GPT writes captions', does: 'GPT suggests the words on stickers. If it is late, StickerDock writes its own.' },
  { key: 'cloud_backup', label: 'Cloud backup', does: 'People can back up their own stickers and packs from the app.' },
  { key: 'stock', label: 'Stock photos', does: 'The built-in collector also takes still photos from Openverse and Wikimedia.' },
]

function SwitchesCard({ on }: { on: Switches }) {
  return (
    <section className="card form" aria-label="Other switches">
      <h2>Other switches</h2>
      <p className="muted small">These are changed outside this panel. Here you can only see them.</p>
      <ul className="people">
        {SWITCHES.map((s) => (
          <li key={s.key}>
            <span>
              <strong>{s.label}</strong>
              <br />
              <span className="muted small">{s.does}</span>
            </span>
            <Pill tone={on[s.key] ? 'ok' : 'neutral'}>{on[s.key] ? 'On' : 'Off'}</Pill>
          </li>
        ))}
      </ul>
    </section>
  )
}

function ProtectedCard({ initial }: { initial: ProtectedPerson[] }) {
  const toast = useToast()
  const [people, setPeople] = useState(initial)
  const [name, setName] = useState('')
  const [note, setNote] = useState('')
  const [confirming, setConfirming] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const add = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    try {
      const p = await api.protectedPeople.add(name, note || null)
      setPeople((all) => [...all, p].sort((a, b) => a.name.localeCompare(b.name)))
      setName('')
      setNote('')
      invalidateReference()
      toast(`${p.name} is now protected`)
    } catch (err) {
      toast(toError(err).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  const remove = async (n: string) => {
    setBusy(true)
    try {
      await api.protectedPeople.remove(n)
      setPeople((all) => all.filter((p) => p.name !== n))
      setConfirming(null)
      invalidateReference()
      toast(`${n} removed from the protected list`)
    } catch (err) {
      toast(toError(err).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  return (
    <section className="card form">
      <h2>Protected people</h2>
      <p className="muted small">
        People with standing Indian court orders against unauthorised use of their persona (memes, GIFs, AI). Stickers that
        depict or name them can't be published from this panel, and StickerDock skips them.
      </p>
      <ul className="people">
        {people.map((p) => (
          <li key={p.name}>
            <span>
              <strong>{p.name}</strong>
              {p.note && <span className="muted small"> · {p.note}</span>}
            </span>
            {confirming === p.name ? (
              <span className="row">
                <button className="btn btn-sm btn-danger" disabled={busy} onClick={() => void remove(p.name)}>
                  Remove
                </button>
                <button className="btn btn-sm btn-ghost" onClick={() => setConfirming(null)}>
                  Keep
                </button>
              </span>
            ) : (
              <button className="btn-icon" onClick={() => setConfirming(p.name)} aria-label={`Remove ${p.name}`}>
                <Icon name="trash" size={16} />
              </button>
            )}
          </li>
        ))}
      </ul>
      <form className="form-row" onSubmit={add}>
        <Field label="Name">
          <input className="input" value={name} onChange={(e) => setName(e.target.value)} required placeholder="Full name as in the order" />
        </Field>
        <Field label="Note">
          <input className="input" value={note} onChange={(e) => setNote(e.target.value)} placeholder="Court, year, scope" />
        </Field>
        <button className="btn" disabled={busy || !name.trim()}>
          <Icon name="plus" size={14} /> Protect
        </button>
      </form>
    </section>
  )
}

export function Settings() {
  const loaded = useAsync(() => Promise.all([api.settings.load(), api.protectedPeople.list()]), [])
  return (
    <div className="page">
      <div className="page-head">
        <h1>Settings</h1>
        <div className="spacer" />
        {loaded.loading && <Spinner />}
      </div>
      {loaded.error && <ErrorNote error={loaded.error} onRetry={loaded.reload} />}
      {loaded.data && (
        <div className="settings-grid">
          <PolicyCard s={loaded.data[0]} />
          <ModerationCard s={loaded.data[0]} />
          <PacksCard s={loaded.data[0]} />
          <QualityCard s={loaded.data[0]} />
          <ScreeningCard s={loaded.data[0]} />
          <StickerFitCard s={loaded.data[0]} />
          <FilmCard s={loaded.data[0]} />
          <ArtCard s={loaded.data[0]} />
          <BudgetsCard s={loaded.data[0]} />
          <CategoriesCard s={loaded.data[0]} />
          <CreateFocusCard s={loaded.data[0]} />
          <AnimatedRecipesCard s={loaded.data[0]} />
          <PackThemesCard s={loaded.data[0]} />
          <SwitchesCard on={loaded.data[0].switches} />
          <ProtectedCard initial={loaded.data[1]} />
        </div>
      )}
    </div>
  )
}

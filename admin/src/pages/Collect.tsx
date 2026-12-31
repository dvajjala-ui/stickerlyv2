import { useMemo, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import type { CollectSetting, HarvestSetting, Iso, SettingValues, SettingsBundle, SourceOutcome } from '../api/types'
import { ChipsInput } from '../components/ChipsInput'
import { Empty, ErrorNote, Field, Pill, Spinner, Toggle } from '../components/ui'
import { HARVEST_PROVIDERS, TOPICS_MAX, collectError, collectSummary, harvestError, normaliseTopics } from '../lib/collectRules'
import { fmtDateTime } from '../lib/format'
import { collectorBadge } from '../lib/signals'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'
import { summariseYield, topicYield, type YieldRow } from '../lib/yield'

/** How many of the newest sources the yield tables look at (the API returns at most 1000). */
const OUTCOMES = 1000

function useCard<K extends 'harvest' | 'collect'>(key: K, initial: SettingValues[K], updatedAt: Iso | undefined) {
  const toast = useToast()
  const [value, setValue] = useState<SettingValues[K]>(initial)
  const [saved, setSaved] = useState<SettingValues[K]>(initial)
  const [at, setAt] = useState(updatedAt)
  const [busy, setBusy] = useState(false)
  const dirty = JSON.stringify(value) !== JSON.stringify(saved)
  const save = async (clean: SettingValues[K]) => {
    setBusy(true)
    try {
      // The stored revision guards against overwriting an edit made elsewhere; null = the row does not exist yet.
      const when = await api.settings.save(key, clean, at ?? null)
      setValue(clean)
      setSaved(clean)
      setAt(when)
      toast('Saved. It counts from the next automatic run')
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  return { value, setValue, dirty, busy, save, at, reset: () => setValue(saved) }
}

function Card({ title, sub, at, dirty, busy, invalid, onSave, onReset, children }: {
  title: string
  sub: ReactNode
  at?: Iso
  dirty: boolean
  busy: boolean
  invalid: string | null
  onSave: () => void
  onReset: () => void
  children: ReactNode
}) {
  return (
    <section className="card form">
      <div className="row-between">
        <h2>{title}</h2>
        <span className="muted small">{at ? `saved ${fmtDateTime(at)}` : 'default values'}</span>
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

/** A whole-number input that keeps an empty entry as NaN, so validation catches it. */
function IntInput({ value, min, max, onChange }: { value: number; min: number; max: number; onChange: (v: number) => void }) {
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

function HarvestCard({ s }: { s: SettingsBundle }) {
  const sec = useCard('harvest', s.harvest, s.updated_at.harvest)
  const v = sec.value
  const set = (patch: Partial<HarvestSetting>) => sec.setValue({ ...v, ...patch })
  const toggleProvider = (p: string, on: boolean) =>
    set({ sources: HARVEST_PROVIDERS.filter((x) => (x === p ? on : v.sources.includes(x))) })
  return (
    <Card
      title="Our own collector"
      sub="It searches Imgflip templates, Openverse and Wikimedia Commons (CC0, public domain, CC BY, CC BY-SA), picks the best ones before downloading, and learns which searches turn into stickers. Everything is stored with its credit."
      at={sec.at}
      dirty={sec.dirty}
      busy={sec.busy}
      invalid={harvestError(v)}
      onSave={() => void sec.save({ ...v, topics: normaliseTopics(v.topics) })}
      onReset={sec.reset}
    >
      <Toggle checked={v.enabled} onChange={(enabled) => set({ enabled })} label="Collector on" />
      <div className="form-grid">
        <Field label="Pictures per day" hint="Never more than this a day (0 to 200)">
          <IntInput value={v.daily_images} min={0} max={200} onChange={(daily_images) => set({ daily_images })} />
        </Field>
        <Field label="Pictures per run" hint="1 to 30 each time the collector runs">
          <IntInput value={v.per_run} min={1} max={30} onChange={(per_run) => set({ per_run })} />
        </Field>
      </div>
      <Field label="Free picture sites">
        <div className="check-grid">
          {HARVEST_PROVIDERS.map((p) => (
            <label key={p} className={`check ${v.sources.includes(p) ? 'is-on' : ''}`}>
              <input type="checkbox" checked={v.sources.includes(p)} onChange={(e) => toggleProvider(p, e.target.checked)} />
              {p}
            </label>
          ))}
        </div>
      </Field>
      <Field label="Your searches" hint="Tried before the built-in themes. At least 3 characters each; Enter or comma adds one.">
        <ChipsInput label="Your searches" value={v.topics} onChange={(topics) => set({ topics })} max={TOPICS_MAX} placeholder="owl reactions, diwali diya…" />
      </Field>
    </Card>
  )
}

function CollectCard({ s }: { s: SettingsBundle }) {
  const sec = useCard('collect', s.collect, s.updated_at.collect)
  const v = sec.value
  const set = (patch: Partial<CollectSetting>) => sec.setValue({ ...v, ...patch })
  return (
    <Card
      title="HandNavigate plan"
      sub="A daily list of topics StickerDock would like. HandNavigate runs on the server and collects from Pinterest twice a day by itself. It does not read this list yet, so changes here do not change what it brings."
      at={sec.at}
      dirty={sec.dirty}
      busy={sec.busy}
      invalid={collectError(v)}
      onSave={() => void sec.save({ ...v, owner_topics: normaliseTopics(v.owner_topics) })}
      onReset={sec.reset}
    >
      <Toggle checked={v.enabled} onChange={(enabled) => set({ enabled })} label="Write the daily list" />
      <div className="form-grid">
        <Field label="Pictures per day" hint="0 to 500">
          <IntInput value={v.daily_images} min={0} max={500} onChange={(daily_images) => set({ daily_images })} />
        </Field>
        <Field label="Pictures per batch" hint="1 to 100">
          <IntInput value={v.job_size} min={1} max={100} onChange={(job_size) => set({ job_size })} />
        </Field>
        <Field label="Topics per batch" hint="1 to 10">
          <IntInput value={v.topics_per_job} min={1} max={10} onChange={(topics_per_job) => set({ topics_per_job })} />
        </Field>
      </div>
      <Field label="Sites to search" hint="Short names such as pinterest, reddit, imgflip, flickr (at most 8)">
        <ChipsInput label="Sites to search" value={v.sources} onChange={(sources) => set({ sources })} max={8} placeholder="pinterest, reddit…" />
      </Field>
      <Field label="Your topics" hint="Queued before the generated ones. At least 3 characters each.">
        <ChipsInput label="Your topics" value={v.owner_topics} onChange={(owner_topics) => set({ owner_topics })} max={TOPICS_MAX} placeholder="indian wedding dance…" />
      </Field>
    </Card>
  )
}

function YieldTable({ rows, keyLabel, link }: { rows: YieldRow[]; keyLabel: string; link?: (r: YieldRow) => string }) {
  return (
    <div className="table-scroll">
      <table className="yield-table">
        <thead>
          <tr>
            <th>{keyLabel}</th>
            {rows.some((r) => r.collector) && <th>Collected by</th>}
            <th className="num">Collected</th>
            <th className="num" title="Not yet turned into stickers or dropped">Waiting</th>
            <th className="num" title="Stickers were made from it">Made</th>
            <th className="num" title="Rejected, failed or taken down">Dropped</th>
            <th className="num" title="Out of those made or dropped, how many became stickers">Share used</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={`${r.key}|${r.collector}`}>
              <td>{link ? <Link to={link(r)}>{r.key}</Link> : r.key}</td>
              {rows.some((x) => x.collector) && (
                <td>{r.collector ? <Pill tone={collectorBadge(r.collector).tone} title={collectorBadge(r.collector).title}>{collectorBadge(r.collector).label}</Pill> : null}</td>
              )}
              <td className="num">{r.total}</td>
              <td className="num">{r.pending}</td>
              <td className="num">{r.made}</td>
              <td className="num">{r.dropped}</td>
              <td className="num">{r.ratePct === null ? '-' : `${r.ratePct}%`}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function YieldSection({ outcomes }: { outcomes: SourceOutcome[] }) {
  const bySite = useMemo(() => summariseYield(outcomes), [outcomes])
  const byTopic = useMemo(() => topicYield(outcomes), [outcomes])
  if (!outcomes.length) return <Empty title="Nothing collected yet">Results show here once pictures arrive.</Empty>
  const oldest = outcomes[outcomes.length - 1].collected_at
  return (
    <>
      <p className="muted small">
        The {outcomes.length} newest pictures, collected since {fmtDateTime(oldest)}. Share used is how many of the decided ones became
        stickers. Pictures still waiting do not count against a site.
      </p>
      <h3>By site</h3>
      <YieldTable
        rows={bySite}
        keyLabel="Site"
        link={(r) => `/sources?site=${encodeURIComponent(r.key)}${r.collector ? `&collector=${encodeURIComponent(r.collector)}` : ''}`}
      />
      {byTopic.length > 0 && (
        <>
          <h3>By search topic</h3>
          <YieldTable rows={byTopic} keyLabel="Topic" />
        </>
      )}
    </>
  )
}

export function Collect() {
  const loaded = useAsync(() => Promise.all([api.settings.load(), api.sources.recentOutcomes(OUTCOMES)]), [])
  const bundle = loaded.data?.[0]
  return (
    <div className="page">
      <div className="page-head">
        <h1>Collect</h1>
        <span className="muted">{bundle ? collectSummary(bundle.harvest, bundle.collect) : ''}</span>
        <div className="spacer" />
        {loaded.loading && <Spinner />}
        <Link to="/sources?collector=harvest" className="btn btn-sm">
          Pictures from our collector
        </Link>
        <Link to="/sources?collector=handnavigate" className="btn btn-sm">
          Pictures from HandNavigate
        </Link>
      </div>
      {loaded.error && <ErrorNote error={loaded.error} onRetry={loaded.reload} />}
      {loaded.data && (
        <>
          <div className="settings-grid">
            <HarvestCard s={loaded.data[0]} />
            <CollectCard s={loaded.data[0]} />
          </div>
          <section className="card">
            <h2>What each site gives</h2>
            <YieldSection outcomes={loaded.data[1]} />
          </section>
        </>
      )}
    </div>
  )
}

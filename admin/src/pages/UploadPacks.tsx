import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import type { EditorialChannel, OwnerPack } from '../api/ownerPacks'
import type { OwnerPacksSetting } from '../api/types'
import { Icon } from '../components/Icon'
import { StickerImage } from '../components/Media'
import { Empty, ErrorNote, Field, Pill, Segmented, Spinner, Toggle, type Tone } from '../components/ui'
import { toStillSticker } from '../lib/convertSticker'
import { filesFromDrop, filesFromPicker } from '../lib/dropFiles'
import { plural, timeAgo } from '../lib/format'
import { useLeaveGuard } from '../lib/leaveGuard'
import { draftError, draftPacks, groupDrop, type DraftPack, type DroppedFile, type PackFile, type Problem } from '../lib/ownerPacks'
import { packCounts, packState, settleKnown, waitText } from '../lib/ownerProgress'
import { categoryOptions, useReference } from '../lib/reference'
import { reasonText } from '../lib/reasons'
import { ownerPacksError } from '../lib/settingsRules'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

const REFRESH_MS = 60_000
const SEND_AT_ONCE = 3

/** Sends files a few at a time. A file that fails is counted, and never stops the others. */
async function sendAll(work: { id: string; bytes: PackFile['bytes'] }[], onSent: () => void): Promise<number> {
  const queue = [...work]
  let failed = 0
  await Promise.all(Array.from({ length: SEND_AT_ONCE }, async () => {
    for (let next = queue.shift(); next; next = queue.shift()) {
      try {
        await api.ownerPacks.send(next.id, next.bytes)
        onSent()
      } catch {
        failed++
      }
    }
  }))
  return failed
}

function Thumb({ file, onRemove }: { file: PackFile; onRemove?: () => void }) {
  const [src, setSrc] = useState('')
  useEffect(() => {
    const url = URL.createObjectURL(new Blob([file.bytes], { type: 'image/webp' }))
    // eslint-disable-next-line react/set-state-in-effect -- an object URL must be made and revoked with the element
    setSrc(url)
    return () => URL.revokeObjectURL(url)
  }, [file.bytes])
  return (
    <span className="owner-thumb" title={file.changed ? `${file.name}. ${file.changed}` : file.name}>
      <StickerImage src={src} alt={file.name} />
      {onRemove && (
        <button type="button" className="owner-thumb-x" aria-label={`Leave out ${file.name}`} onClick={onRemove}>
          <Icon name="x" size={12} />
        </button>
      )}
    </span>
  )
}

function Problems({ items }: { items: Problem[] }) {
  if (!items.length) return null
  return (
    <details className="owner-problems" open={items.length <= 5}>
      <summary>{plural(items.length, 'file')} left out</summary>
      <ul>
        {items.map((p, i) => (
          <li key={`${p.name}-${i}`}><strong>{p.name}</strong>: {p.reason}</li>
        ))}
      </ul>
    </details>
  )
}

// ------------------------------------------------------------------ the switch and the queue

function QueueCard({ waiting, readToday }: { waiting: number; readToday: number }) {
  const toast = useToast()
  const saved = useAsync(() => api.settings.load(), [])
  const [draft, setDraft] = useState<OwnerPacksSetting | null>(null)
  const [busy, setBusy] = useState(false)
  if (saved.error) return <ErrorNote error={saved.error} onRetry={saved.reload} />
  if (!saved.data) return <Spinner label="Loading settings" />
  const current = saved.data.owner_packs
  const value = draft ?? current
  const invalid = ownerPacksError(value)
  const save = async (next: OwnerPacksSetting) => {
    setBusy(true)
    try {
      await api.settings.save('owner_packs', next, saved.data?.updated_at.owner_packs ?? null)
      setDraft(null)
      toast(next.enabled ? 'Saved. Uploaded packs are checked in the next automatic run' : 'Saved. Uploaded packs wait')
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      saved.reload()
      setBusy(false)
    }
  }
  return (
    <section className="card">
      <div className="owner-queue">
        <Toggle checked={current.enabled} disabled={busy} onChange={(enabled) => void save({ ...current, enabled })} label="Check and publish uploaded packs" />
        <Field label="Uploads checked per day" error={invalid} hint="About 34 to 52 pictures can be read a day in all. The rest of the day is for collected pictures.">
          <input className="input input-num" type="number" min={0} step={1} value={Number.isFinite(value.reads_per_day) ? value.reads_per_day : ''}
            onChange={(e) => setDraft({ ...value, reads_per_day: e.target.value.trim() === '' ? Number.NaN : Number(e.target.value) })} />
        </Field>
        {draft && <button className="btn btn-sm btn-volt" disabled={busy || !!invalid} onClick={() => void save({ ...value, enabled: current.enabled })}>Save</button>}
      </div>
      <p className="muted small">{waitText(waiting, readToday, current)}</p>
    </section>
  )
}

// ------------------------------------------------------------------ drafts

interface Sending {
  done: number
  total: number
}

function DraftCard({ pack, categories, channels, adultLane, sending, onChange, onRemove, onSend }: {
  pack: DraftPack
  categories: string[]
  channels: EditorialChannel[]
  adultLane: boolean
  sending: Sending | undefined
  onChange: (patch: Partial<DraftPack>) => void
  onRemove: () => void
  onSend: () => void
}) {
  const error = draftError(pack)
  const changed = pack.files.filter((f) => f.changed).length
  return (
    <section className="card owner-draft">
      <div className="pill-row">
        <Pill tone={pack.kind === 'animated' ? 'info' : 'neutral'}>{pack.kind === 'animated' ? 'Moving' : 'Still'}</Pill>
        {pack.volume > 1 && <Pill>Vol {pack.volume}</Pill>}
        <span className="muted small">{plural(pack.files.length, 'sticker')}{changed > 0 && `, ${changed} converted or resized`}</span>
      </div>
      <div className="owner-thumbs">
        {pack.files.map((f) => (
          <Thumb key={f.sha256} file={f} onRemove={sending ? undefined : () => onChange({ files: pack.files.filter((x) => x !== f) })} />
        ))}
      </div>
      <Problems items={pack.problems} />
      <fieldset className="owner-fields" disabled={!!sending}>
        <Field label="Title">
          <input className="input" maxLength={120} value={pack.title} placeholder="Name this pack" onChange={(e) => onChange({ title: e.target.value })} />
        </Field>
        <div className="field">
          <span className="field-label">Lane</span>
          <Segmented label="Lane" value={pack.rating} onChange={(rating) => onChange({ rating })} options={[{ value: 'general', label: 'General' }, { value: 'adult', label: '18+' }]} />
        </div>
        <Field label="Category">
          <select className="select" value={pack.category} onChange={(e) => onChange({ category: e.target.value })}>
            {categoryOptions(categories, pack.category).map((c) => <option key={c} value={c}>{c.replace(/_/g, ' ')}</option>)}
          </select>
        </Field>
        {channels.length > 0 && <Field label="Publish under">
          <select className="select" value={pack.editorialChannelId ?? ''}
            onChange={(e) => onChange({ editorialChannelId: e.target.value || undefined })}>
            <option value="">StickerDock</option>
            {channels.map((channel) => <option key={channel.id} value={channel.id}>StickerDock · {channel.name}</option>)}
          </select>
        </Field>}
        <Field label="Where they come from" hint="Shown as the credit. Leave empty for your own work.">
          <input className="input" type="url" value={pack.sourceUrl} placeholder="https://" onChange={(e) => onChange({ sourceUrl: e.target.value })} />
        </Field>
        <Toggle checked={pack.aiGenerated} onChange={(aiGenerated) => onChange({ aiGenerated })} label="Made with AI" />
      </fieldset>
      {pack.rating === 'adult' && !adultLane && <p className="note note-warn">The 18+ lane is off in Settings, so every sticker here would be refused.</p>}
      <div className="row-actions">
        <button className="btn btn-sm btn-volt" disabled={!!error || !!sending} onClick={onSend}>
          <Icon name="upload" size={14} /> {sending ? `Sending ${sending.done} of ${sending.total}` : 'Upload pack'}
        </button>
        <button className="btn btn-sm btn-ghost" disabled={!!sending} onClick={onRemove}>Remove</button>
        {error && <span className="muted small">{error}</span>}
      </div>
    </section>
  )
}

// ------------------------------------------------------------------ uploaded packs

const STATE: Record<ReturnType<typeof packState>, { label: string; tone: Tone }> = {
  unsent: { label: 'Files missing', tone: 'warn' },
  waiting: { label: 'Waiting', tone: 'neutral' },
  checking: { label: 'Being checked', tone: 'info' },
  title: { label: 'Needs another title', tone: 'warn' },
  public: { label: 'Public', tone: 'ok' },
  refused: { label: 'Refused', tone: 'danger' },
}

function UploadedPack({ pack, channelName, onChanged }: { pack: OwnerPack; channelName?: string; onChanged: () => void }) {
  const toast = useToast()
  const [title, setTitle] = useState(pack.title)
  const [busy, setBusy] = useState(false)
  const n = packCounts(pack)
  const state = packState(pack)
  const refused = pack.items.filter((i) => i.state === 'refused')
  const act = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true)
    try {
      await work()
      toast(done)
      onChanged()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  return (
    <article className="owner-pack">
      <div className="pill-row">
        <strong>{pack.title}{pack.volume > 1 && ` Vol ${pack.volume}`}</strong>
        {channelName && <Pill>StickerDock · {channelName}</Pill>}
        <Pill tone={STATE[state].tone}>{STATE[state].label}</Pill>
        {pack.rating === 'adult' && <Pill tone="danger">18+</Pill>}
        <Pill>{pack.kind === 'animated' ? 'Moving' : 'Still'}</Pill>
        <span className="muted small">{timeAgo(pack.created_at)}</span>
        {pack.pack_id && <Link to={`/packs/${pack.pack_id}`}>Open pack</Link>}
      </div>
      <p className="muted small">
        {n.public} public, {n.waiting} waiting, {n.refused} refused{n.unsent > 0 && `, ${n.unsent} not sent`}
      </p>
      {n.public > 0 && (
        <div className="owner-thumbs">
          {pack.items.filter((i) => i.file_path).map((i) => (
            <span key={i.id} className="owner-thumb" title={i.label}><StickerImage src={api.stickers.publicUrl(i.file_path!)} alt={i.label} /></span>
          ))}
        </div>
      )}
      <Problems items={refused.map((i) => ({ name: i.label || 'Sticker', reason: reasonText(i.reason) }))} />
      {state === 'refused' && <p className="note note-warn">Fewer than 3 stickers passed, so there is no pack. The ones that passed are public on their own.</p>}
      {n.unsent > 0 && (
        <p className="note note-warn">
          <span>Drop the same files above to send the missing ones.</span>
          <button className="btn btn-sm" disabled={busy} onClick={() => void act(() => api.ownerPacks.dropUnsent(pack.id), 'The missing files are left out')}>
            Go on without them
          </button>
        </p>
      )}
      {state === 'title' && (
        <form className="owner-rename" onSubmit={(e) => { e.preventDefault(); void act(() => api.ownerPacks.rename(pack.id, title), 'Saved. The next automatic run makes it public') }}>
          <Field label="New title" hint="The title names a protected person, or has words that do not belong in this lane.">
            <input className="input" maxLength={120} value={title} onChange={(e) => setTitle(e.target.value)} />
          </Field>
          <button className="btn btn-sm btn-volt" disabled={busy || !title.trim() || title.trim() === pack.title}>Save title</button>
        </form>
      )}
    </article>
  )
}

// ------------------------------------------------------------------ page

export function UploadPacks() {
  const toast = useToast()
  const ref = useReference()
  const lane = useAsync(() => api.settings.load().then((s) => s.publish_policy.adult_lane), [])
  const list = useAsync(() => api.ownerPacks.list(), [])
  const channels = useAsync(() => api.ownerPacks.listChannels(), [])
  const [channelName, setChannelName] = useState('')
  const [creatingChannel, setCreatingChannel] = useState(false)
  const [drafts, setDrafts] = useState<DraftPack[]>([])
  const [loose, setLoose] = useState<Problem[]>([])
  const [reading, setReading] = useState(false)
  const [sending, setSending] = useState<Record<string, Sending>>({})
  const [over, setOver] = useState(false)
  const folderInput = useRef<HTMLInputElement>(null)
  const { reload } = list
  const active = Object.keys(sending).length > 0
  useLeaveGuard(active || drafts.length > 0, 'Leave this page? Packs you have not uploaded yet will be lost.')

  useEffect(() => {
    folderInput.current?.setAttribute('webkitdirectory', '')
    const timer = window.setInterval(reload, REFRESH_MS)
    return () => window.clearInterval(timer)
  }, [reload])

  const change = (key: string, patch: Partial<DraftPack>) => setDrafts((all) => all.map((p) => (p.key === key ? { ...p, ...patch } : p)))

  const createChannel = async () => {
    setCreatingChannel(true)
    try {
      await api.ownerPacks.createChannel(channelName.trim())
      setChannelName('')
      channels.reload()
      toast('Editorial channel added')
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setCreatingChannel(false)
    }
  }

  const add = useCallback(async (get: () => Promise<DroppedFile[]>) => {
    setReading(true)
    try {
      const dropped = await get()
      if (!dropped.length) return
      const { groups, problems } = await groupDrop(dropped)
      const seen = new Map(drafts.flatMap((p) => p.files.map((f) => [f.sha256, f.name] as const)))
      const made = await draftPacks(groups, { category: ref.categories.includes('reactions') ? 'reactions' : ref.categories[0] ?? 'reactions' }, seen, toStillSticker)
      const hashes = made.flatMap((p) => p.files.map((f) => f.sha256))
      const { packs, resume } = settleKnown(made, hashes.length ? await api.ownerPacks.check(hashes) : [])
      setLoose((old) => [...problems, ...old].slice(0, 200))
      setDrafts((all) => [...all, ...packs])
      if (resume.length) {
        const failed = await sendAll(resume, () => undefined)
        if (resume.length > failed) toast(`Sent ${plural(resume.length - failed, 'file')} missing from an earlier upload`)
        if (failed) toast(`${plural(failed, 'file')} could not be sent. Check your connection and drop them again`, 'error')
        reload()
      }
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setReading(false)
    }
  }, [drafts, ref.categories, reload, toast])

  const send = async (pack: DraftPack) => {
    const total = pack.files.length
    setSending((all) => ({ ...all, [pack.key]: { done: 0, total } }))
    try {
      const ids = await api.ownerPacks.create(pack)
      // From here the pack is on the server: whatever happens next, it shows in the list below with what is missing.
      const failed = await sendAll(pack.files.map((f) => ({ id: ids.get(f.sha256)!, bytes: f.bytes })), () =>
        setSending((all) => ({ ...all, [pack.key]: { done: (all[pack.key]?.done ?? 0) + 1, total } })))
      setDrafts((all) => all.filter((p) => p.key !== pack.key))
      if (failed) toast(`${plural(failed, 'file')} could not be sent. Drop the same files again to send them`, 'error')
      else toast(`Uploaded ${pack.title.trim()}`)
      reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setSending(({ [pack.key]: _done, ...rest }) => rest)
    }
  }

  const sendable = useMemo(() => drafts.filter((p) => !draftError(p) && !sending[p.key]), [drafts, sending])
  const sendEvery = async () => {
    for (const pack of sendable) await send(pack)
  }

  if (list.error && /list_owner_packs|schema cache/i.test(list.error.message)) {
    return (
      <div className="page">
        <div className="page-head"><h1>Upload packs</h1></div>
        <Empty title="Not switched on yet">The database needs an update before packs can be uploaded here (file 20261224000004_owner_packs.sql).</Empty>
      </div>
    )
  }

  return (
    <div className="page">
      <div className="page-head">
        <h1>Upload packs</h1>
        <div className="spacer" />
        {(list.loading || reading) && <Spinner label={reading ? 'Reading files' : undefined} />}
      </div>
      <p className="muted small">
        Stickers are published exactly as you upload them, credited to StickerDock and never to a person. Each one is checked against
        the content rules first. A pack goes public when all its stickers are checked and at least 3 passed.
      </p>

      <section className="card upload">
        <label
          className={`dropzone ${over ? 'is-over' : ''}`}
          onDragOver={(e) => { e.preventDefault(); setOver(true) }}
          onDragLeave={() => setOver(false)}
          onDrop={(e) => {
            e.preventDefault()
            setOver(false)
            if (reading) return
            const found = filesFromDrop(e.dataTransfer) // starts now: the drop is empty after this event
            void add(() => found)
          }}
        >
          <Icon name="upload" size={22} />
          <span><strong>Drop packs, folders or stickers here</strong> or click to choose files.</span>
          <span className="muted small">.wastickers and .zip packs, WebP stickers (still and moving), PNG and JPG pictures. Each archive or folder becomes a pack.</span>
          <input type="file" multiple disabled={reading} accept=".wastickers,.zip,image/webp,image/png,image/jpeg"
            onChange={(e) => { const files = [...(e.target.files ?? [])]; e.target.value = ''; void add(async () => filesFromPicker(files)) }} />
        </label>
        <input ref={folderInput} type="file" multiple hidden
          onChange={(e) => { const files = [...(e.target.files ?? [])]; e.target.value = ''; void add(async () => filesFromPicker(files)) }} />
        <div className="row-actions">
          <button type="button" className="btn btn-sm" disabled={reading} onClick={() => folderInput.current?.click()}>Choose a folder</button>
        </div>
        <Problems items={loose} />
        {loose.length > 0 && <button className="btn btn-sm btn-ghost" onClick={() => setLoose([])}>Clear list</button>}
      </section>

      <QueueCard waiting={list.data?.waiting ?? 0} readToday={list.data?.read_today ?? 0} />

      {channels.data && <section className="card">
        <h2>Editorial channels</h2>
        <form className="owner-rename" onSubmit={(e) => { e.preventDefault(); void createChannel() }}>
          <Field label="Channel name" hint="The public credit starts with StickerDock.">
            <input className="input" value={channelName} maxLength={40} onChange={(e) => setChannelName(e.target.value)} />
          </Field>
          <button className="btn btn-sm" disabled={creatingChannel || channelName.trim().length < 2}>Add channel</button>
        </form>
      </section>}

      {drafts.length > 0 && (
        <div className="page-head">
          <h2>Ready to upload</h2>
          <span className="muted">{plural(drafts.length, 'pack')}</span>
          <div className="spacer" />
          <button className="btn btn-volt" disabled={!sendable.length || active} onClick={() => void sendEvery()}>
            Upload {plural(sendable.length, 'pack')}
          </button>
        </div>
      )}
      {drafts.map((p) => (
        <DraftCard key={p.key} pack={p} categories={ref.categories} channels={channels.data ?? []} adultLane={lane.data ?? true} sending={sending[p.key]}
          onChange={(patch) => change(p.key, patch)} onRemove={() => setDrafts((all) => all.filter((x) => x.key !== p.key))} onSend={() => void send(p)} />
      ))}

      <section className="card">
        <h2>Uploaded packs</h2>
        {list.error && <ErrorNote error={list.error} onRetry={reload} />}
        {list.data && !list.data.packs.length && <Empty title="No packs uploaded yet">They show here with their progress.</Empty>}
        {list.data?.packs.map((p) => <UploadedPack key={`${p.id}-${p.title}`} pack={p}
          channelName={channels.data?.find((channel) => channel.id === p.editorial_channel_id)?.name} onChanged={reload} />)}
      </section>
    </div>
  )
}

import { useState } from 'react'
import { api } from '../api'
import type { PackRow, Report, StickerRow, TargetType } from '../api/types'
import { answerText, type ReportAction } from '../lib/reportClock'
import { toError, useAsync } from '../lib/useAsync'
import { Drawer } from './Drawer'
import { StickerImage } from './Media'
import { ErrorNote, Field, Spinner } from './ui'

export interface Reported {
  type: TargetType
  id: string
  reports: Report[]
  sticker?: StickerRow
  pack?: PackRow | null
}

const TITLE: Record<ReportAction, string> = {
  take_down: 'Take down for good?',
  remove_sticker: 'Remove one sticker everywhere',
  keep_down: 'Keep it down?',
  keep: 'Keep it?',
  answer: 'Write an answer',
}

function button(action: ReportAction, type: TargetType, hidden: boolean): string {
  if (action === 'take_down') return `Take the ${type} down`
  if (action === 'remove_sticker') return 'Remove this sticker'
  if (action === 'keep_down') return 'Keep it down'
  if (action === 'keep') return hidden ? 'Put it back' : 'Keep it'
  return 'Send the answer'
}

function what(action: ReportAction, type: TargetType, hidden: boolean): string {
  if (action === 'take_down') {
    return type === 'pack'
      ? 'The pack goes away for everybody. Its stickers stay, also in other packs. This cannot be undone.'
      : 'The sticker goes away for everybody, in every pack, and cannot come back. This cannot be undone.'
  }
  if (action === 'remove_sticker') return 'Choose the sticker that is the problem. The rest of the pack stays.'
  if (action === 'keep_down') return `The ${type} stays hidden and the reports are closed. You can still put it back later.`
  if (action === 'keep') return hidden ? `The report was wrong. The ${type} is shown again and the reports are closed.` : 'The report was wrong. Nothing changes and the reports are closed.'
  return 'The report stays open, and the 24 hours stop.'
}

/** One question before anything happens, with the text that goes to the person who reported. */
export function AnswerReport({ about, action, onClose, onDone }: { about: Reported; action: ReportAction; onClose: () => void; onDone: (mails: number, filesLeft: number) => void }) {
  const hidden = (about.sticker?.status ?? about.pack?.status) === 'hidden'
  const waiting = about.reports.filter((r) => r.contact_email)
  const [message, setMessage] = useState(() => answerText(action, about.type))
  const [chosen, setChosen] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<Error | null>(null)
  const inside = useAsync(async () => (action === 'remove_sticker' ? (await api.packs.items(about.id)).map((i) => i.sticker).filter((s) => s.status !== 'taken_down') : []), [about.id, action])
  const packs = useAsync(async () => {
    const id = action === 'remove_sticker' ? chosen : action === 'take_down' && about.type === 'sticker' ? about.id : null
    return id ? await api.packs.forSticker(id) : null
  }, [about.id, about.type, action, chosen])
  const left = inside.data ? inside.data.filter((s) => s.status === 'published').length - 1 : 0

  const send = async () => {
    setBusy(true)
    setError(null)
    try {
      let mails = 0
      // An answer goes to each person; everything else closes all reports about it at once.
      for (const r of action === 'answer' ? waiting : about.reports.slice(0, 1)) {
        mails += await api.reports.answer(r.id, action, waiting.length ? message : '', chosen)
      }
      let filesLeft = 0
      if (action === 'take_down' || action === 'remove_sticker') {
        // The sticker is gone already; a file that would not go must not look like a failed takedown.
        filesLeft = await api.takedowns.removeFiles().catch(() => 1)
      }
      onDone(mails, filesLeft)
    } catch (e) {
      setError(toError(e))
      setBusy(false)
    }
  }

  const danger = action === 'take_down' || action === 'remove_sticker'
  return (
    <Drawer
      title={TITLE[action]}
      onClose={onClose}
      footer={
        <>
          <button className="btn" onClick={onClose} disabled={busy}>Cancel</button>
          <button
            className={`btn ${danger ? 'btn-danger' : 'btn-volt'}`}
            disabled={busy || (action === 'remove_sticker' && !chosen) || (action === 'answer' && !message.trim())}
            onClick={() => void send()}
          >
            {button(action, about.type, hidden)}
          </button>
        </>
      }
    >
      <p>{what(action, about.type, hidden)}</p>
      {action === 'remove_sticker' && (
        <>
          {inside.loading && <Spinner />}
          {inside.error && <ErrorNote error={inside.error} onRetry={inside.reload} />}
          <div className="pick-sticker" role="radiogroup" aria-label="Sticker to remove">
            {(inside.data ?? []).map((s) => (
              <label key={s.id} className={chosen === s.id ? 'is-on' : ''}>
                <input type="radio" name="sticker" value={s.id} checked={chosen === s.id} onChange={() => setChosen(s.id)} />
                <StickerImage src={api.stickers.publicUrl(s.file_path)} alt={s.caption ?? 'sticker'} size={84} />
              </label>
            ))}
          </div>
          {chosen && left < 3 && <p className="report-warn">The pack then has {left}. WhatsApp needs 3, so the pack is hidden until you add more.</p>}
        </>
      )}
      {packs.data && (
        <p className="muted small">
          {packs.data.length ? `It is in ${packs.data.length} pack${packs.data.length === 1 ? '' : 's'}: ${packs.data.map((p) => p.title).join(', ')}.` : 'It is in no pack.'}
        </p>
      )}
      {waiting.length > 0 ? (
        <Field label={`Mail to ${waiting.length === 1 ? 'the person' : `${waiting.length} people`} who reported it`} hint={action === 'answer' ? undefined : 'Leave it empty to send nothing.'}>
          <textarea className="input" rows={5} maxLength={1500} value={message} onChange={(e) => setMessage(e.target.value)} />
        </Field>
      ) : (
        <p className="muted small">Nobody left an address, so no mail is sent. They see the result under their report number.</p>
      )}
      {error && <ErrorNote error={error} />}
    </Drawer>
  )
}

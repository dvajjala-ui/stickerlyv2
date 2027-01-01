import { useState } from 'react'
import { api } from '../api'
import type { Sender } from '../api/types'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'
import { BulkConfirm } from './BulkConfirm'
import { Icon } from './Icon'
import { ErrorNote, Pill, Spinner } from './ui'

/** The person who sent in a sticker, by their made-up name, and the button that stops them from sending more (task 47). */
export function SenderBlock({ stickerId }: { stickerId: string }) {
  const toast = useToast()
  const [changed, setChanged] = useState<Sender | null>(null)
  const [asking, setAsking] = useState(false)
  const [busy, setBusy] = useState(false)
  const found = useAsync(() => api.stickers.sender(stickerId), [stickerId])
  const sender = changed ?? found.data

  const change = async (on: boolean) => {
    setBusy(true)
    try {
      setChanged(await api.stickers.sender(stickerId, on))
      toast(on ? 'This person can no longer send anything in' : 'This person can send in again', 'ok')
      setAsking(false)
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  if (found.error) return <ErrorNote error={found.error} onRetry={found.reload} />
  if (!sender) return <Spinner label="Looking up the sender…" />
  return (
    <>
      <div className="row">
        <span>{sender.pseudonym}</span>
        {sender.blocked && <Pill tone="danger">stopped</Pill>}
        {asking ? (
          <BulkConfirm text="Stop this person from sending in anything more?" label="Stop them" danger busy={busy}
            onConfirm={() => void change(true)} onCancel={() => setAsking(false)} />
        ) : sender.blocked ? (
          <button className="btn btn-sm" disabled={busy} onClick={() => void change(false)}>Let them send again</button>
        ) : (
          <button className="btn btn-sm btn-danger" onClick={() => setAsking(true)}>
            <Icon name="shield" size={14} /> Stop this person
          </button>
        )}
      </div>
      <p className="muted small">What they already have public stays. Take that down on its own.</p>
    </>
  )
}

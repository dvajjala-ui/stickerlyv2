import { useState } from 'react'
import { api } from '../api'
import { REPORT_REASONS, type StickerRow } from '../api/types'
import { reportReasonLabel } from '../lib/labels'
import { removeEverywhereText } from '../lib/removeEverywhere'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'
import { BulkConfirm } from './BulkConfirm'
import { ErrorNote, Spinner } from './ui'

/** Takes one sticker down for everybody, straight from the pack it is in (task 49). */
export function RemoveEverywhere({ sticker, onDone, onCancel }: { sticker: StickerRow; onDone: () => void; onCancel: () => void }) {
  const toast = useToast()
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const packs = useAsync(() => api.packs.holding(sticker.id), [sticker.id])

  const remove = async () => {
    setBusy(true)
    try {
      await api.takedowns.takeDown('sticker', sticker.id, `admin:${reason}`)
    } catch (e) {
      toast(toError(e).message, 'error')
      setBusy(false)
      return
    }
    try {
      const left = await api.takedowns.removeFiles()
      toast(left ? `Removed for everybody, but ${left} files could not be deleted yet` : 'Removed for everybody', left ? 'error' : 'ok')
    } catch (e) {
      toast(`Removed for everybody, but its file is still stored: ${toError(e).message}`, 'error')
    }
    onDone()
  }

  if (packs.error) return <ErrorNote error={packs.error} onRetry={packs.reload} />
  if (!packs.data) return <Spinner label="Looking up its packs…" />
  return (
    <div className="remove-everywhere">
      <select className="select" value={reason} disabled={busy} onChange={(e) => setReason(e.target.value)} aria-label="Why it is removed">
        <option value="">Choose a reason</option>
        {REPORT_REASONS.map((r) => (
          <option key={r} value={r}>
            {reportReasonLabel(r)}
          </option>
        ))}
      </select>
      <BulkConfirm text={removeEverywhereText(packs.data, sticker.status === 'published')} label="Remove everywhere" danger
        busy={busy} disabled={!reason} onConfirm={() => void remove()} onCancel={onCancel} />
    </div>
  )
}

/** Confirm step inside the bulk action bar: the message states the count, focus lands on the safe choice. */
export function BulkConfirm({ text, label, danger, busy, onConfirm, onCancel }: {
  text: string
  label: string
  /** Irreversible action: the confirm button is red. */
  danger?: boolean
  busy: boolean
  onConfirm: () => void
  onCancel: () => void
}) {
  return (
    <>
      <span className="bulk-confirm" role="alert">{text}</span>
      <button className={`btn btn-sm ${danger ? 'btn-danger' : 'btn-volt'}`} disabled={busy} onClick={onConfirm}>
        {label}
      </button>
      <button className="btn btn-sm" disabled={busy} onClick={onCancel} autoFocus>
        Cancel
      </button>
    </>
  )
}

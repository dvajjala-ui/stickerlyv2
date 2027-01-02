/** Confirm step inside the bulk action bar: the message states the count, focus lands on the safe choice. */
export function BulkConfirm({ text, label, danger, busy, disabled, onConfirm, onCancel }: {
  text: string
  label: string
  /** Irreversible action: the confirm button is red. */
  danger?: boolean
  busy: boolean
  /** Something is still missing, such as a reason; Cancel stays open. */
  disabled?: boolean
  onConfirm: () => void
  onCancel: () => void
}) {
  return (
    <>
      <span className="bulk-confirm" role="alert">{text}</span>
      <button className={`btn btn-sm ${danger ? 'btn-danger' : 'btn-volt'}`} disabled={busy || disabled} onClick={onConfirm}>
        {label}
      </button>
      <button className="btn btn-sm" disabled={busy} onClick={onCancel} autoFocus>
        Cancel
      </button>
    </>
  )
}

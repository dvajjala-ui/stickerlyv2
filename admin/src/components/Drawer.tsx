import { useEffect, useId, useRef, type ReactNode } from 'react'
import { Icon } from './Icon'

/** Right-hand detail panel (full screen on phones). Esc or the backdrop closes it. */
export function Drawer({
  title,
  onClose,
  children,
  footer,
  wide,
}: {
  title: ReactNode
  onClose: () => void
  children: ReactNode
  footer?: ReactNode
  wide?: boolean
}) {
  const panel = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  const titleId = useId()
  useEffect(() => {
    close.current = onClose
  })

  // Mount-only: focus the panel, listen for Esc, restore focus on close.
  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null
    panel.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close.current()
      // Tab stays inside the panel: the page behind it is covered.
      if (e.key !== 'Tab' || !panel.current) return
      const items = [...panel.current.querySelectorAll<HTMLElement>('a[href], button, input, select, textarea, summary, [tabindex="0"]')]
        .filter((el) => !el.matches(':disabled') && el.getClientRects().length > 0)
      if (!items.length) return
      const first = items[0]
      const last = items[items.length - 1]
      const at = document.activeElement
      if (e.shiftKey ? at === first || at === panel.current : at === last || !panel.current.contains(at)) {
        e.preventDefault()
        ;(e.shiftKey ? last : first).focus()
      }
    }
    window.addEventListener('keydown', onKey)
    document.body.classList.add('has-drawer')
    return () => {
      window.removeEventListener('keydown', onKey)
      document.body.classList.remove('has-drawer')
      prev?.focus?.()
    }
  }, [])

  return (
    <div className="drawer-root">
      <div className="drawer-backdrop" onClick={() => close.current()} />
      <div className={`drawer ${wide ? 'drawer-wide' : ''}`} role="dialog" aria-modal="true" aria-labelledby={titleId} tabIndex={-1} ref={panel}>
        <header className="drawer-head">
          <div className="drawer-title" id={titleId}>{title}</div>
          <button className="btn-icon" onClick={() => close.current()} aria-label="Close">
            <Icon name="x" />
          </button>
        </header>
        <div className="drawer-body">{children}</div>
        {footer && <footer className="drawer-foot">{footer}</footer>}
      </div>
    </div>
  )
}

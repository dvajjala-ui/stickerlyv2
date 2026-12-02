import { useEffect } from 'react'

export interface LinkClick {
  /** The link's resolved href. */
  href: string
  /** The link's target attribute ('' when none). */
  target: string
  download: boolean
  button: number
  /** Ctrl/Cmd/Shift/Alt held: the browser opens it elsewhere. */
  modified: boolean
}

/**
 * Whether clicking this link moves this tab to another page of the panel (client-side navigation, which
 * `beforeunload` never sees). Other origins unload the page, so the browser's own prompt covers them.
 */
export function leavesPageInApp(click: LinkClick, current: string): boolean {
  if (click.button !== 0 || click.modified || click.download) return false
  if (click.target && click.target !== '_self') return false
  const from = parseUrl(current)
  const to = from && parseUrl(click.href, from)
  if (!from || !to || to.origin !== from.origin) return false
  return to.pathname !== from.pathname || to.search !== from.search
}

function parseUrl(href: string, base?: URL): URL | null {
  try {
    return new URL(href, base)
  } catch {
    return null
  }
}

/**
 * While `active`, asks before unsaved edits are lost: the browser prompt on reload/close, and a confirm on
 * in-app links (menu, back arrow). Listens in the capture phase so a cancelled click never reaches the router.
 */
export function useLeaveGuard(active: boolean, message = 'Leave this page? Your unsaved changes will be lost.'): void {
  useEffect(() => {
    if (!active) return
    const onUnload = (e: BeforeUnloadEvent) => e.preventDefault()
    const onClick = (e: MouseEvent) => {
      if (e.defaultPrevented) return
      const link = e.target instanceof Element ? e.target.closest('a[href]') : null
      if (!(link instanceof HTMLAnchorElement)) return
      const click: LinkClick = {
        href: link.href,
        target: link.target,
        download: link.hasAttribute('download'),
        button: e.button,
        modified: e.metaKey || e.ctrlKey || e.shiftKey || e.altKey,
      }
      if (!leavesPageInApp(click, window.location.href) || window.confirm(message)) return
      e.preventDefault()
      e.stopPropagation()
    }
    window.addEventListener('beforeunload', onUnload)
    document.addEventListener('click', onClick, true)
    return () => {
      window.removeEventListener('beforeunload', onUnload)
      document.removeEventListener('click', onClick, true)
    }
  }, [active, message])
}

// An expired or reused email sign-in link comes back as #error=…&error_code=…&error_description=… (or the same
// in the query string).

const ERROR_KEYS = ['error', 'error_code', 'error_description']

/** The message for a failed sign-in link in this location, or null. */
export function linkErrorMessage(hash: string, search: string): string | null {
  const msg = new URLSearchParams(hash.replace(/^#/, '')).get('error_description') ?? new URLSearchParams(search).get('error_description')
  return msg ? `That sign-in link didn't work (${msg}). Request a new one below.` : null
}

function strip(part: string, prefix: '#' | '?'): string {
  const params = new URLSearchParams(part.replace(/^[#?]/, ''))
  for (const k of ERROR_KEYS) params.delete(k)
  const rest = params.toString()
  return rest ? `${prefix}${rest}` : ''
}

/**
 * The same hash and query without the link's error parameters, or null when there are none. Removing them once
 * read keeps the old error from showing again on the next sign-in screen (e.g. after signing out).
 */
export function withoutLinkError(hash: string, search: string): { hash: string; search: string } | null {
  const has = (part: string) => {
    const params = new URLSearchParams(part.replace(/^[#?]/, ''))
    return ERROR_KEYS.some((k) => params.has(k))
  }
  if (!has(hash) && !has(search)) return null
  return { hash: has(hash) ? strip(hash, '#') : hash, search: has(search) ? strip(search, '?') : search }
}

/**
 * The query a search box should report for what is typed, or null when the list already shows it. The URL keeps
 * the trimmed text, so "office " (a space typed before a pause) is the same search as "office": nothing is sent,
 * paging is not reset, and the box keeps the space instead of being overwritten with the URL's value.
 */
export function searchToSend(text: string, current: string): string | null {
  const q = text.trim()
  return q === current.trim() ? null : q
}

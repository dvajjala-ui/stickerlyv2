// A list page "after the last row of the page before", instead of "rows 61 to 120". Rows that arrive or leave in the
// meantime then neither repeat a row nor hide one. The order always ends on the row's id, so it has no ties.

export interface OrderKey {
  column: string
  /** Lowest first; the default is highest first. */
  asc?: boolean
  /** The column can be empty; such rows come last. */
  nullable?: boolean
}

/** The order key values of one row, in the order of the keys. */
export type Cursor = readonly (string | number | null)[]

type Row = object

const read = (row: Row, column: string) => ((row as Record<string, unknown>)[column] ?? null) as string | number | null

export function cursorOf(row: Row, keys: readonly OrderKey[]): Cursor {
  return keys.map((k) => read(row, k.column))
}

function compareValues(key: OrderKey, a: string | number | null, b: string | number | null): number {
  if (a === b) return 0
  if (a === null) return 1
  if (b === null) return -1
  return (a < b) === !!key.asc ? -1 : 1
}

function compareCursors(keys: readonly OrderKey[], a: Cursor, b: Cursor): number {
  for (let i = 0; i < keys.length; i++) {
    const c = compareValues(keys[i], a[i], b[i])
    if (c) return c
  }
  return 0
}

export function compareRows(keys: readonly OrderKey[]) {
  return (a: Row, b: Row) => compareCursors(keys, cursorOf(a, keys), cursorOf(b, keys))
}

/** Sorted rows of the demo data: one page of them, and the cursor of its last row. */
export function slicePage<T extends Row>(rows: readonly T[], keys: readonly OrderKey[], page: { offset: number; limit: number; after?: Cursor }) {
  const after = page.after
  const left = after ? rows.filter((r) => compareCursors(keys, cursorOf(r, keys), after) > 0) : rows.slice(page.offset)
  const out = left.slice(0, page.limit)
  return {
    rows: out,
    total: after ? page.offset + left.length : rows.length,
    next: out.length ? cursorOf(out[out.length - 1], keys) : undefined,
  }
}

interface Orderable<Q> {
  order(column: string, options?: { ascending?: boolean; nullsFirst?: boolean }): Q
}

export function orderBy<Q extends Orderable<Q>>(query: Q, keys: readonly OrderKey[]): Q {
  return keys.reduce((q, k) => q.order(k.column, { ascending: !!k.asc, ...(k.nullable ? { nullsFirst: false } : {}) }), query)
}

/** The PostgREST `or` filter for the rows that come after the cursor. */
export function afterFilter(keys: readonly OrderKey[], cursor: Cursor): string {
  const quote = (v: string | number) => (typeof v === 'number' ? String(v) : `"${v.replace(/["\\]/g, '\\$&')}"`)
  const same = (column: string, v: string | number | null) => (v === null ? `${column}.is.null` : `${column}.eq.${quote(v)}`)
  return keys
    .flatMap((k, i) => {
      const v = cursor[i]
      if (v === null) return [] // empty values come last: nothing follows them on this column
      const past = `${k.column}.${k.asc ? 'gt' : 'lt'}.${quote(v)}`
      const step = k.nullable ? `or(${past},${k.column}.is.null)` : past
      const ties = keys.slice(0, i).map((t, j) => same(t.column, cursor[j]))
      return [ties.length ? `and(${[...ties, step].join(',')})` : step]
    })
    .join(',')
}

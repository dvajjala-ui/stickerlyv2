import { useEffect, useRef, useState } from 'react'
import { api } from '../api'
import { plural } from '../lib/format'
import {
  BUCKET_LABEL, KEEP_RECORDS_NOTE, PERMANENT, WIPE_BUCKETS, confirmPhrase, phraseMatches, planWipe, previewPacks, readCatalogue, runWipe, sumCounts, summarize,
  type Catalogue, type WipeProgress, type WipeScope, type WipeSummary,
} from '../lib/startFresh'
import { useToast } from '../lib/toast'
import { toError } from '../lib/useAsync'

type Stage = 'idle' | 'reading' | 'review' | 'running' | 'done'
interface Packs {
  remove: number
  of: number
}

/**
 * "Start fresh" on the Stickers page: wipes the sticker catalogue on purpose, after the live counts are shown and the
 * owner has typed a confirmation tied to the count. One confirmation covers the whole run.
 */
export function StartFresh({ onDone }: { onDone: () => void }) {
  const toast = useToast()
  const [stage, setStage] = useState<Stage>('idle')
  const [cat, setCat] = useState<Catalogue | null>(null)
  const [packs, setPacks] = useState<Packs | null>(null)
  const [scope, setScope] = useState<WipeScope>({ keepRejected: false, keepTakenDown: false })
  const [typed, setTyped] = useState('')
  const [progress, setProgress] = useState<WipeProgress | null>(null)
  const [summary, setSummary] = useState<(WipeSummary & { left: string[] }) | null>(null)
  const stop = useRef(false)

  // Closing the tab mid-run would stop it between batches; say so.
  useEffect(() => {
    if (stage !== 'running') return
    const warn = (e: BeforeUnloadEvent) => e.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [stage])

  const plan = cat ? planWipe(cat.rows, scope) : null
  const count = plan ? plan.selected.length : 0

  const read = async () => {
    setStage('reading')
    setTyped('')
    try {
      const c = await readCatalogue(api.stickers)
      setCat(c)
      setPacks(await previewPacks(api.packs, planWipe(c.rows, scope).selected))
      setStage('review')
    } catch (e) {
      toast(toError(e).message, 'error')
      setStage(cat ? 'review' : 'idle')
    }
  }
  const chooseScope = (next: WipeScope) => {
    setScope(next)
    setTyped('')
    if (cat) void previewPacks(api.packs, planWipe(cat.rows, next).selected).then(setPacks)
  }
  const close = () => {
    setStage('idle')
    setCat(null)
    setPacks(null)
    setSummary(null)
    setProgress(null)
    setTyped('')
  }
  const run = async () => {
    if (!plan || !phraseMatches(typed, count)) return
    stop.current = false
    setStage('running')
    setProgress({ done: 0, total: count, stage: 'stickers' })
    try {
      const result = await runWipe(api, plan, { onProgress: setProgress, shouldStop: () => stop.current })
      const s = summarize(result)
      setSummary({ ...s, left: result.filesLeft.map((f) => `${f.bucket}/${f.path}`) })
      toast(s.headline, s.tone)
    } catch (e) {
      const message = toError(e).message
      setSummary({ tone: 'error', headline: 'The run failed unexpectedly.', lines: [`${message}. Some stickers may already be deleted: check the Stickers list, then run Start fresh again to finish.`], left: [] })
      toast(message, 'error')
    } finally {
      setStage('done')
      onDone()
    }
  }

  if (stage === 'idle') {
    return (
      <div className="row-between start-fresh-idle">
        <span className="muted small">Want to clear the library and begin again?</span>
        <button className="btn btn-sm btn-danger-outline" onClick={() => void read()}>
          Start fresh…
        </button>
      </div>
    )
  }

  if (stage === 'reading') {
    return (
      <section className="note note-block" aria-label="Start fresh" aria-busy="true">
        <strong>Start fresh</strong>
        <p className="muted small">Counting what is in the library right now…</p>
      </section>
    )
  }

  if (stage === 'running') {
    return (
      <section className="note note-danger note-block" aria-label="Start fresh" role="status">
        <strong>{progress?.stage === 'packs' ? 'Cleaning up empty packs…' : 'Deleting stickers…'}</strong>
        <p className="small">
          {progress?.stage === 'packs' ? 'Almost done.' : `${progress?.done ?? 0} of ${progress?.total ?? count} done.`} Keep this tab open.
        </p>
        <progress value={progress?.done ?? 0} max={Math.max(progress?.total ?? count, 1)} style={{ width: '100%' }} />
        <div className="row">
          <button className="btn btn-sm" onClick={() => (stop.current = true)}>
            Stop after this batch
          </button>
        </div>
      </section>
    )
  }

  if (stage === 'done' && summary) {
    return (
      <section className={`note note-block ${summary.tone === 'ok' ? 'note-ok' : 'note-danger'}`} aria-label="Start fresh result" role="status">
        <strong>{summary.headline}</strong>
        <ul>
          {summary.lines.map((l) => (
            <li key={l}>{l}</li>
          ))}
        </ul>
        {summary.left.length > 0 && (
          <details>
            <summary>Files still in storage ({summary.left.length})</summary>
            <ul className="small">
              {summary.left.slice(0, 50).map((p) => (
                <li key={p}>
                  <code>{p}</code>
                </li>
              ))}
              {summary.left.length > 50 && <li>…and {summary.left.length - 50} more</li>}
            </ul>
          </details>
        )}
        <div className="row">
          <button className="btn btn-sm" onClick={close}>
            Close
          </button>
        </div>
      </section>
    )
  }

  if (!cat || !plan) return null
  const total = sumCounts(plan.all)
  const records = plan.all.rejected + plan.all.taken_down
  const ready = phraseMatches(typed, count) && !cat.unsteady
  return (
    <section className="note note-danger note-block" aria-label="Start fresh">
      <div className="row-between">
        <strong>Start fresh: delete the library</strong>
        <button className="btn btn-sm btn-ghost" onClick={() => void read()}>
          Count again
        </button>
      </div>
      <p>
        <strong>{PERMANENT}</strong>
      </p>
      <div className="table-wrap">
        <table className="table" aria-label="What Start fresh will delete">
          <thead>
            <tr>
              <th>Status</th>
              <th>In the library now</th>
              <th>Will be deleted</th>
            </tr>
          </thead>
          <tbody>
            {WIPE_BUCKETS.map((b) => (
              <tr key={b}>
                <td>
                  {BUCKET_LABEL[b]}
                  {b === 'archived' && <span className="faint"> (archived 3 Dec)</span>}
                </td>
                <td>{plan.all[b]}</td>
                <td>{plan.deleting[b]}</td>
              </tr>
            ))}
            <tr>
              <td>
                <strong>Total</strong>
              </td>
              <td>
                <strong>{total}</strong>
              </td>
              <td>
                <strong>{count}</strong>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      {cat.truncated && (
        <p className="small" role="alert">
          The library has {cat.total} stickers; one run handles {cat.rows.length}. Run Start fresh again afterwards to finish.
        </p>
      )}
      {cat.unsteady && (
        <p className="small" role="alert">
          The library changed while it was being counted, so these numbers may be off. Press “Count again”.
        </p>
      )}

      <fieldset className="stack-sm" style={{ border: 0, padding: 0, margin: '8px 0' }}>
        <legend className="small">
          <strong>What to delete</strong> (everything, unless you keep these)
        </legend>
        <label className="row">
          <input type="checkbox" checked={scope.keepRejected} onChange={(e) => chooseScope({ ...scope, keepRejected: e.target.checked })} />
          <span>Keep rejected stickers ({plan.all.rejected})</span>
        </label>
        <label className="row">
          <input type="checkbox" checked={scope.keepTakenDown} onChange={(e) => chooseScope({ ...scope, keepTakenDown: e.target.checked })} />
          <span>Keep taken-down stickers ({plan.all.taken_down})</span>
        </label>
        {records > 0 && <span className="muted small">{KEEP_RECORDS_NOTE}</span>}
      </fieldset>

      <ul className="small">
        <li>Their {count === 1 ? 'image file is' : `${count} image files are`} deleted from storage too, not just the list entries.</li>
        <li>
          {packs
            ? `Packs left with no stickers are deleted: ${packs.remove} of ${plural(packs.of, 'pack')}. Taken-down packs are kept as a record.`
            : 'Packs left with no stickers are deleted too (the count could not be worked out).'}
        </li>
        <li>Takedown fingerprints are never deleted, so blocked material stays blocked.</li>
        <li>Pause collecting first: stickers made while this runs are not part of the count above.</li>
      </ul>

      <label className="stack-sm">
        <span className="small">
          To confirm, type <code>{confirmPhrase(count)}</code>
        </span>
        <input
          className="input"
          value={typed}
          onChange={(e) => setTyped(e.target.value)}
          placeholder="Type the words above"
          autoComplete="off"
          spellCheck={false}
          disabled={count === 0}
          aria-label="Type the confirmation words"
        />
      </label>
      <div className="row">
        <button className="btn btn-sm btn-danger" disabled={!ready} onClick={() => void run()}>
          {count === 0 ? 'Nothing to delete' : `Permanently delete ${plural(count, 'sticker')}`}
        </button>
        <button className="btn btn-sm" onClick={close} autoFocus>
          Cancel
        </button>
      </div>
    </section>
  )
}

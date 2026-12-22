import { useEffect, useRef, useState, type PointerEvent } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import type { Grade, StickerGrade } from '../api/grades'
import type { StickerRow } from '../api/types'
import { StickerImage } from '../components/Media'
import { Empty, ErrorNote, Pill, Spinner, Toggle } from '../components/ui'
import { collectAll } from '../lib/bulk'
import { GRADE_TARGET, gradeQueue, keyAction, swipeGrade, tally, type GradeAction } from '../lib/grading'
import { useToast } from '../lib/toast'
import { toError, useAsync } from '../lib/useAsync'

function Progress({ label, have }: { label: string; have: number }) {
  return (
    <div className="meter">
      <div className="meter-head">
        <span className="meter-label">{label}</span>
        <span className="meter-value">
          <strong>{have}</strong> <span className="muted">of {GRADE_TARGET}</span>
        </span>
      </div>
      <div className="meter-track" role="progressbar" aria-label={`${label} stickers graded`} aria-valuenow={Math.min(have, GRADE_TARGET)} aria-valuemin={0} aria-valuemax={GRADE_TARGET}>
        <span style={{ width: `${Math.min(100, (have / GRADE_TARGET) * 100)}%` }} />
      </div>
    </div>
  )
}

/** One sticker at a time: Good, Bad or Skip, by button, key or swipe. */
function Grader({ stickers, initial }: { stickers: StickerRow[]; initial: StickerGrade[] }) {
  const toast = useToast()
  const [grades, setGrades] = useState(() => new Map<string, Grade>(initial.map((g) => [g.sticker_id, g.grade])))
  const [skipped, setSkipped] = useState<string[]>([])
  const [history, setHistory] = useState<string[]>([])
  const [said, setSaid] = useState('')
  const busy = useRef(false)
  const [saving, setSaving] = useState(false)
  const swipe = useRef<{ x: number; y: number } | null>(null)

  const queue = gradeQueue(stickers, new Set(grades.keys()), skipped)
  const current = queue[0]
  const counts = tally([...grades.values()].map((grade) => ({ grade })))
  const done = counts.good >= GRADE_TARGET && counts.bad >= GRADE_TARGET

  const save = async (id: string, grade: Grade | null) => {
    busy.current = true
    setSaving(true)
    try {
      await api.grades.set(id, grade)
      setGrades((m) => {
        const next = new Map(m)
        if (grade) next.set(id, grade)
        else next.delete(id)
        return next
      })
      return true
    } catch (e) {
      toast(toError(e).message, 'error')
      return false
    } finally {
      busy.current = false
      setSaving(false)
    }
  }

  const act = async (action: GradeAction) => {
    if (busy.current) return
    if (action === 'undo') {
      const last = history.at(-1)
      if (!last || !(await save(last, null))) return
      setHistory((h) => h.slice(0, -1))
      setSkipped((all) => all.filter((x) => x !== last))
      setSaid('Last grade removed')
      return
    }
    if (!current) return
    if (action === 'skip') {
      setSkipped((all) => [...all.filter((x) => x !== current.id), current.id])
      setSaid('Skipped')
      return
    }
    if (!(await save(current.id, action))) return
    setHistory((h) => [...h, current.id])
    setSaid(`Marked ${action}`)
  }

  const actRef = useRef(act)
  useEffect(() => {
    actRef.current = act
  })
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const typing = e.target instanceof HTMLElement && !!e.target.closest('input, textarea, select, [contenteditable]')
      const action = keyAction({ key: e.key, ctrlKey: e.ctrlKey, metaKey: e.metaKey, altKey: e.altKey, repeat: e.repeat, typing })
      if (!action) return
      e.preventDefault()
      void actRef.current(action)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const onSwipeEnd = (e: PointerEvent) => {
    const from = swipe.current
    swipe.current = null
    if (!from) return
    const grade = swipeGrade(e.clientX - from.x, e.clientY - from.y)
    if (grade) void act(grade)
  }

  return (
    <>
      <div className="grade-progress">
        <Progress label="Good" have={counts.good} />
        <Progress label="Bad" have={counts.bad} />
      </div>
      {done && <div className="note note-ok">You have {GRADE_TARGET} of each. That is all that was asked; more grades only help.</div>}
      <p className="sr-only" role="status">{said}</p>

      {current ? (
        <section className="card grade-card">
          <div
            className="grade-picture"
            onPointerDown={(e) => {
              if (e.pointerType !== 'mouse') swipe.current = { x: e.clientX, y: e.clientY }
            }}
            onPointerUp={onSwipeEnd}
            onPointerCancel={() => (swipe.current = null)}
          >
            <StickerImage src={api.stickers.publicUrl(current.file_path)} alt={current.caption ?? 'Sticker without a caption'} />
          </div>
          <div className="grade-meta">
            <div className="grade-small" title="About the size people see in a chat">
              <StickerImage src={api.stickers.publicUrl(current.file_path)} alt="" size={96} />
              <span className="faint small">In a chat</span>
            </div>
            <div className="stack-sm">
              <strong>{current.caption || 'No caption'}</strong>
              <div className="pill-row">
                {current.rating === 'adult' && <Pill tone="danger">18+</Pill>}
                {current.kind === 'animated' && <Pill tone="info">Animated</Pill>}
                {current.status !== 'published' && <Pill tone="danger">Hidden</Pill>}
              </div>
              <Link to={`/stickers?status=${current.status}&id=${current.id}`} className="small">Open details</Link>
            </div>
          </div>
          <p className="muted small">Would you send it to a friend?</p>
          <div className="grade-buttons">
            <button type="button" className="btn" disabled={saving} onClick={() => void act('bad')} aria-keyshortcuts="b ArrowLeft">
              Bad <kbd>B</kbd>
            </button>
            <button type="button" className="btn btn-ghost" disabled={saving} onClick={() => void act('skip')} aria-keyshortcuts="s">
              Skip <kbd>S</kbd>
            </button>
            <button type="button" className="btn btn-volt" disabled={saving} onClick={() => void act('good')} aria-keyshortcuts="g ArrowRight">
              Good <kbd>G</kbd>
            </button>
          </div>
        </section>
      ) : (
        <Empty title="Nothing left to grade">Every sticker in this list has a grade. New ones appear after the next worker run.</Empty>
      )}

      <div className="row">
        <button type="button" className="btn btn-sm" disabled={saving || history.length === 0} onClick={() => void act('undo')} aria-keyshortcuts="u Backspace">
          Undo last grade
        </button>
        <span className="muted small">{queue.length} left to grade. On a phone you can also swipe the picture: right is good, left is bad.</span>
      </div>
    </>
  )
}

export function GradePage() {
  const [withHidden, setWithHidden] = useState(false)
  const load = useAsync(async () => {
    const [grades, stickers] = await Promise.all([
      api.grades.list(),
      collectAll((offset, limit) =>
        api.stickers.list({ status: withHidden ? ['published', 'hidden'] : 'published', sort: 'created' }, { offset, limit })),
    ])
    return { grades, stickers: stickers.rows, withHidden }
  }, [withHidden])
  // While the other list loads, the previous one is still held: never grade from it.
  const data = load.data?.withHidden === withHidden ? load.data : undefined
  const missing = load.error && /sticker_grades|schema cache|does not exist/i.test(load.error.message)

  return (
    <div className="page page-narrow">
      <div className="page-head">
        <h1>Grade stickers</h1>
        <div className="spacer" />
        {load.loading && <Spinner />}
      </div>
      <p className="muted small">
        Grade {GRADE_TARGET} good and {GRADE_TARGET} bad stickers once. They are the examples the automatic quality judge is compared with.
        Grading changes nothing about what is live.
      </p>
      <Toggle checked={withHidden} onChange={setWithHidden} label="Include hidden stickers (handy for finding bad ones)" />
      {missing ? (
        <div className="note note-warn">Grading is not switched on in the database yet (the sticker grades migration has not been applied).</div>
      ) : (
        load.error && <ErrorNote error={load.error} onRetry={load.reload} />
      )}
      {load.loading && !data && <Spinner label="Loading stickers…" />}
      {data && <Grader key={String(data.withHidden)} stickers={data.stickers} initial={data.grades} />}
    </div>
  )
}

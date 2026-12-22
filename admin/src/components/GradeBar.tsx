import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api'
import type { Grade } from '../api/grades'
import { istDayStart } from '../lib/format'
import { toError, useAsync } from '../lib/useAsync'
import { useToast } from '../lib/toast'

/**
 * The owner's grade of a finished sticker (TODO 20 F): would you send it? Grades are the examples the sticker judge is
 * measured against, and today's share of good ones is the "3 in 5" target. Hidden until the grades migration is applied.
 */
export function GradeBar({ stickerId }: { stickerId: string }) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const state = useAsync(async () => {
    const [grade, today] = await Promise.all([
      api.grades.get(stickerId),
      api.grades.summary(istDayStart().toISOString()),
    ])
    return { grade, today }
  }, [stickerId])
  if (state.error) return null
  const current = state.data?.grade?.grade ?? null
  const today = state.data?.today
  const graded = today ? today.good + today.bad : 0

  const choose = async (grade: Grade) => {
    setBusy(true)
    try {
      await api.grades.set(stickerId, current === grade ? null : grade)
      state.reload()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="grade-bar">
      <span className="muted small">Would you send it?</span>
      <button type="button" aria-pressed={current === 'good'} disabled={busy || state.loading}
        className={`btn btn-sm ${current === 'good' ? 'btn-volt' : 'btn-ghost'}`} onClick={() => void choose('good')}>
        Good
      </button>
      <button type="button" aria-pressed={current === 'bad'} disabled={busy || state.loading}
        className={`btn btn-sm ${current === 'bad' ? 'btn-ink' : 'btn-ghost'}`} onClick={() => void choose('bad')}>
        Bad
      </button>
      {today && graded > 0 && (
        <span className="faint small">
          Today {today.good} of {graded} good ({Math.round((today.good / graded) * 100)}%, target 60%)
        </span>
      )}
      <Link to="/grade" className="small">Grade many at once</Link>
    </div>
  )
}

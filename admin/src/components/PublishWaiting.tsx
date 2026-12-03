import { useState } from 'react'
import { api } from '../api'
import { bulkReport, collectAll, runBatches } from '../lib/bulk'
import {
  WAITING_STATUSES, packConfirmText, planPackPublish, planStickerPublish, planTotal, runStickerPublish, stickerConfirmText, stickerSummaryText,
  type PackPublishPlan, type StickerPublishPlan,
} from '../lib/bulkPublish'
import { useReference } from '../lib/reference'
import { SAFETY_NOTE } from '../lib/publishingMode'
import { useToast } from '../lib/toast'
import { toError } from '../lib/useAsync'

/** Rows collected per run; a larger backlog is published in several runs. */
const COLLECT_CAP = 5000

/** Publishes every draft or held sticker in one go, behind a confirmation that states the exact count. */
export function PublishWaitingStickers({ onDone }: { onDone: () => void }) {
  const toast = useToast()
  const ref = useReference()
  const [busy, setBusy] = useState(false)
  const [plan, setPlan] = useState<{ plan: StickerPublishPlan; truncated: boolean } | null>(null)
  const [result, setResult] = useState<string | null>(null)

  const prepare = async () => {
    setBusy(true)
    setResult(null)
    try {
      const all = await collectAll((offset, limit) => api.stickers.list({ status: WAITING_STATUSES, sort: 'created' }, { offset, limit }), COLLECT_CAP)
      setPlan({ plan: planStickerPublish(all.rows, ref.protectedNames), truncated: all.truncated })
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  const confirm = async () => {
    if (!plan) return
    setBusy(true)
    try {
      const summary = await runStickerPublish(api.stickers, plan.plan)
      setResult(stickerSummaryText(summary, plan.plan))
      toast(`Published ${summary.published}`, summary.failed ? 'error' : 'ok')
      setPlan(null)
      onDone()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const n = plan ? planTotal(plan.plan) : 0
  return (
    <section className="note note-block" aria-label="Publish everything waiting">
      <div className="row-between">
        <strong>Publish everything waiting</strong>
        {!plan && (
          <button className="btn btn-sm btn-volt" disabled={busy || !ref.ready} onClick={() => void prepare()}>
            {busy ? 'Counting…' : 'Publish all waiting…'}
          </button>
        )}
      </div>
      <p className="muted small">
        Draft and held pictures go live on Discover. A video sticker is never published here — open it on the Stickers page and watch the whole clip first. {SAFETY_NOTE}
      </p>
      {plan && (
        <div className="row">
          {n === 0 ? (
            <span className="bulk-confirm">Nothing to publish{plan.plan.archived ? `: ${plan.plan.archived} archived stay archived` : ''}{plan.plan.skipped.length ? `, ${plan.plan.skipped.length} break a publish rule` : ''}.</span>
          ) : (
            <span className="bulk-confirm" role="alert">
              {stickerConfirmText(plan.plan)}
              {plan.truncated ? ` Only the first ${COLLECT_CAP} waiting rows were collected; run it again for the rest.` : ''}
            </span>
          )}
          {n > 0 && (
            <button className="btn btn-sm btn-volt" disabled={busy} onClick={() => void confirm()}>
              Publish {n}
            </button>
          )}
          <button className="btn btn-sm" disabled={busy} onClick={() => setPlan(null)} autoFocus>
            {n === 0 ? 'Close' : 'Cancel'}
          </button>
        </div>
      )}
      {plan && plan.plan.skipped.length > 0 && (
        <ul className="small">
          {plan.plan.skipped.slice(0, 20).map((s) => (
            <li key={s.id}>
              <strong>{s.caption}</strong>: {s.reasons.join('; ')}
            </li>
          ))}
          {plan.plan.skipped.length > 20 && <li>…and {plan.plan.skipped.length - 20} more</li>}
        </ul>
      )}
      {result && <p role="status">{result}</p>}
    </section>
  )
}

/** Same for packs stuck in draft. Publish stickers first: a pack needs live stickers to count. */
export function PublishWaitingPacks({ onDone }: { onDone: () => void }) {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const [plan, setPlan] = useState<PackPublishPlan | null>(null)
  const [result, setResult] = useState<string | null>(null)

  const prepare = async () => {
    setBusy(true)
    setResult(null)
    try {
      const all = await collectAll((offset, limit) => api.packs.list({ status: 'draft' }, { offset, limit }), COLLECT_CAP)
      setPlan(planPackPublish(all.rows))
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }
  const confirm = async () => {
    if (!plan) return
    setBusy(true)
    try {
      const out = await runBatches(plan.publish, (batch) => api.packs.setStatusMany(batch, 'published'))
      const report = bulkReport('Published', plan.publish.length, out, plan.thin ? { count: plan.thin, why: 'too few live stickers' } : null)
      setResult(report.message)
      toast(report.message, report.tone)
      setPlan(null)
      onDone()
    } catch (e) {
      toast(toError(e).message, 'error')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="note note-block" aria-label="Publish draft packs">
      <div className="row-between">
        <strong>Publish draft packs</strong>
        {!plan && (
          <button className="btn btn-sm btn-volt" disabled={busy} onClick={() => void prepare()}>
            {busy ? 'Counting…' : 'Publish all drafts…'}
          </button>
        )}
      </div>
      <p className="muted small">Archived and taken-down packs are never touched. {SAFETY_NOTE}</p>
      {plan && (
        <div className="row">
          <span className="bulk-confirm" role="alert">{plan.publish.length ? packConfirmText(plan) : `No draft pack is ready${plan.thin ? `: ${plan.thin} have fewer than 3 live stickers` : ''}.`}</span>
          {plan.publish.length > 0 && (
            <button className="btn btn-sm btn-volt" disabled={busy} onClick={() => void confirm()}>
              Publish {plan.publish.length}
            </button>
          )}
          <button className="btn btn-sm" disabled={busy} onClick={() => setPlan(null)} autoFocus>
            {plan.publish.length ? 'Cancel' : 'Close'}
          </button>
        </div>
      )}
      {result && <p role="status">{result}</p>}
    </section>
  )
}

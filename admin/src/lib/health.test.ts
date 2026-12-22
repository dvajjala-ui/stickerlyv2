import { describe, expect, it } from 'vitest'
import type { WorkerRun } from '../api/types'
import { needsYou, workerHealth } from './health'

const NOW = new Date('2026-12-23T12:00:00Z')
const run = (stage: string, hoursAgo: number, ok: boolean | null): WorkerRun => ({
  id: hoursAgo * 10, stage, ok, summary: {}, finished_at: null,
  started_at: new Date(NOW.getTime() - hoursAgo * 3_600_000).toISOString(),
})

describe('worker health', () => {
  it('is fine when the newest run of every step succeeded', () => {
    expect(workerHealth([run('analyze', 1, true), run('analyze', 5, false), run('make', 2, true)], NOW).tone).toBe('ok')
  })

  it('names a step whose newest finished run failed', () => {
    const health = workerHealth([run('analyze', 0.5, null), run('analyze', 1, false), run('make', 2, true)], NOW)
    expect(health).toMatchObject({ tone: 'danger', title: 'Problem with: Read pictures' })
  })

  it('says so when nothing has run for a day, or ever', () => {
    expect(workerHealth([run('make', 30, true)], NOW).title).toContain('has not run')
    expect(workerHealth([], NOW).tone).toBe('warn')
  })
})

describe('what needs the owner', () => {
  const nothing = { openReports: 0, proposals: 0, ownDrafts: 0, failedSources: 0, grades: { good: 20, bad: 25 } }

  it('is empty when there is nothing to do', () => {
    expect(needsYou(nothing)).toEqual([])
    expect(needsYou({ ...nothing, proposals: null, ownDrafts: null, grades: null })).toEqual([])
  })

  it('puts reports first and links each job to its page', () => {
    const todo = needsYou({ openReports: 2, proposals: 1, ownDrafts: 3, failedSources: 4, grades: { good: 22, bad: 3 } })
    expect(todo.map((t) => t.to)).toEqual(['/reports', '/packs?tab=building', '/packs?tab=building', '/sources?status=failed', '/grade'])
    expect(todo[0]).toMatchObject({ urgent: true, text: 'Act on 2 open reports' })
    expect(todo.at(-1)!.text).toBe('Grade stickers: 20 of 20 good, 3 of 20 bad')
  })
})

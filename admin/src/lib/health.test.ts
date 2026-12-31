import { describe, expect, it } from 'vitest'
import type { WorkerRun } from '../api/types'
import { headline, needsYou, quietWarnings, workerHealth } from './health'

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

describe('what has gone quiet', () => {
  const ago = (hours: number) => new Date(NOW.getTime() - hours * 3_600_000).toISOString()

  it('says nothing while pictures and packs come in', () => {
    expect(quietWarnings({ lastCollected: ago(35), lastPack: ago(47) }, NOW)).toEqual([])
  })

  it('warns when nothing was collected for 36 hours or no pack came out for 48', () => {
    const both = quietWarnings({ lastCollected: ago(37), lastPack: ago(49) }, NOW)
    expect(both.map((w) => [w.tone, w.title, w.to])).toEqual([
      ['warn', 'No new pictures from Pinterest for over 36 hours', '/sources'],
      ['warn', 'No new pack for over 48 hours', '/packs?tab=building'],
    ])
    expect(both[0].detail).toContain('37h ago')
    // The time is when StickerDock copied the picture, so either side may have stopped.
    expect(both[0].detail).toContain('signed out')
    expect(both[0].detail).toContain('not have fetched')
  })

  it('says when a read failed, and warns when there never was one', () => {
    expect(quietWarnings({ lastCollected: undefined, lastPack: undefined }, NOW).map((w) => w.title))
      .toEqual(['Could not check for new pictures', 'Could not check for new packs'])
    expect(quietWarnings({ lastCollected: null, lastPack: null }, NOW).map((w) => w.title)).toEqual(['No pictures from Pinterest yet', 'No pack from StickerDock yet'])
  })

  it('does not say everything is working above a warning', () => {
    const ok = { tone: 'ok' as const, title: 'Everything is working', detail: 'Last run 1h ago.' }
    const bad = { tone: 'danger' as const, title: 'Problem with: publish', detail: '' }
    const quiet = quietWarnings({ lastCollected: ago(37), lastPack: ago(1) }, NOW)
    expect(headline(ok, [])).toBe(ok)
    expect(headline(ok, quiet)).toEqual({ tone: 'warn', title: 'The automatic runs work, but see below', detail: ok.detail })
    expect(headline(bad, quiet)).toBe(bad)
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

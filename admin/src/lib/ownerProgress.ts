// How uploaded packs read on the Upload packs page. Pure.

import type { KnownFile, OwnerPack } from '../api/ownerPacks'
import type { OwnerPacksSetting } from '../api/types'
import { plural } from './format'
import type { DraftPack, PackFile } from './ownerPacks'
import { reasonText } from './reasons'

export interface PackCounts {
  unsent: number
  waiting: number
  public: number
  refused: number
}

export function packCounts(p: Pick<OwnerPack, 'items'>): PackCounts {
  const n: PackCounts = { unsent: 0, waiting: 0, public: 0, refused: 0 }
  for (const i of p.items) n[i.state === 'pending' ? (i.sent ? 'waiting' : 'unsent') : i.state]++
  return n
}

export type PackProgress = 'unsent' | 'waiting' | 'checking' | 'title' | 'public' | 'refused'

export function packState(p: Pick<OwnerPack, 'items' | 'state' | 'note'>): PackProgress {
  if (p.state !== 'open') return p.state
  if (p.note === 'title_blocked') return 'title'
  const n = packCounts(p)
  if (n.unsent) return 'unsent'
  return n.public + n.refused > 0 ? 'checking' : 'waiting'
}

/** The line under the switch: how many wait, and about how long that takes at today's setting. */
export function waitText(waiting: number, readToday: number, s: OwnerPacksSetting): string {
  const today = `${readToday} checked today.`
  if (!waiting) return `No uploads waiting. ${today}`
  const queue = `${plural(waiting, 'sticker')} waiting. ${today}`
  if (!s.enabled) return `${queue} Checking is off, so they stay private until you switch it on.`
  if (s.reads_per_day <= 0) return `${queue} The daily number is 0, so none are checked.`
  const days = Math.ceil(waiting / s.reads_per_day)
  return `${queue} At ${s.reads_per_day} a day that takes at least ${plural(days, 'day')}.`
}

function knownReason(k: KnownFile): string {
  if (k.state === 'sent') return 'Uploaded before.'
  if (k.state === 'refused') return `Refused before: ${reasonText(k.reason)}.`
  if (k.state === 'taken_down') return 'Taken down before, so it stays blocked.'
  return 'Already in the library.'
}

/**
 * Takes the files the project already knows out of new packs: ones that never arrived are sent to the pack they belong
 * to (`resume`), the others are listed as problems. A pack left with neither files nor problems disappears.
 */
export function settleKnown(packs: DraftPack[], known: KnownFile[]): { packs: DraftPack[]; resume: { id: string; bytes: PackFile['bytes'] }[] } {
  const bySha = new Map(known.map((k) => [k.sha256, k]))
  const resume: { id: string; bytes: PackFile['bytes'] }[] = []
  const left = packs.map((p) => {
    const problems = [...p.problems]
    const files = p.files.filter((f) => {
      const k = bySha.get(f.sha256)
      if (!k) return true
      if (k.state === 'resume' && k.item_id) resume.push({ id: k.item_id, bytes: f.bytes })
      else problems.push({ name: f.name, reason: knownReason(k) })
      return false
    })
    return { ...p, files, problems }
  })
  return { packs: left.filter((p) => p.files.length || p.problems.length), resume }
}

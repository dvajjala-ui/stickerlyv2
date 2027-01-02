// Plain words for the stored technical values. Only the display changes: filters, URLs and the database keep the values.

import type { Origin, ReportReason } from '../api/types'

const pick = (table: Record<string, string>, value: string): string =>
  Object.hasOwn(table, value) ? table[value] : value.replace(/_/g, ' ')

const STATUS: Record<string, string> = {
  // collected pictures
  new: 'New',
  screened: 'Next to read',
  analyzing: 'Being read',
  analyzed: 'Ready to make',
  used: 'Used',
  rejected: 'Rejected',
  failed: 'Failed',
  // stickers, packs, reports
  taken_down: 'Taken down',
  draft: 'Draft',
  held: 'Held',
  hidden: 'Hidden',
  published: 'Published',
  archived: 'Archived',
  open: 'Open',
  actioned: 'Taken down',
  dismissed: 'Dismissed',
  /** Sources filter only: not yet read by the worker. */
  waiting: 'Waiting to be read',
}
export const statusLabel = (status: string): string => pick(STATUS, status)

const STAGE: Record<string, string> = {
  collect: 'Collect pictures',
  harvest: 'Search for pictures',
  prescreen: 'First check',
  confirm: 'Second look',
  analyze: 'Read pictures',
  make: 'Make stickers',
  create: 'Make stickers',
  judge: 'Check quality',
  pack: 'Build packs',
  compose: 'Build packs',
  publish: 'Publish',
  trends: 'Find trends',
}
export const stageLabel = (stage: string): string => pick(STAGE, stage)

const REASON: Record<ReportReason, string> = {
  copyright: 'Copyright',
  person: 'My photo / a real person',
  hate: 'Hate or abuse',
  sexual: 'Sexual content',
  minor: 'Involves a child',
  other: 'Other',
}
export const reportReasonLabel = (reason: string): string => pick(REASON, reason)

const RECIPE: Record<string, string> = {
  direct: 'Used as found',
  caption: 'With our caption',
  cutout: 'Cut-out',
  motion: 'Moving',
  remake: 'Remade',
  original: 'Original',
  upload: 'Uploaded',
}
export const recipeLabel = (recipe: string): string => pick(RECIPE, recipe)

const NSFW: Record<string, string> = {
  none: 'Clean',
  suggestive: 'Suggestive (18+)',
  explicit: 'Explicit (never published)',
  unknown: 'Not checked yet',
}
export const nsfwLabel = (level: string): string => pick(NSFW, level)

/** Where a sticker comes from, in the owner's words. */
export const ORIGIN_LABEL: Record<Origin, string> = { ours: 'Ours', collected: 'Collected', person: 'Sent in by a person' }

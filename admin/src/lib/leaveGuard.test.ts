import { describe, expect, it } from 'vitest'
import { leavesPageInApp, type LinkClick } from './leaveGuard'

const HERE = 'https://admin.example.test/admin/packs/1234?x=1'
const click = (href: string, extra: Partial<LinkClick> = {}): LinkClick => ({ href, target: '', download: false, button: 0, modified: false, ...extra })

describe('leavesPageInApp (D2)', () => {
  it('flags plain clicks on links to another page of the panel', () => {
    expect(leavesPageInApp(click('https://admin.example.test/admin/packs'), HERE)).toBe(true)
    expect(leavesPageInApp(click('/admin/stickers?status=draft'), HERE)).toBe(true)
    expect(leavesPageInApp(click('https://admin.example.test/admin/packs/1234?x=2'), HERE)).toBe(true)
  })

  it('ignores links that keep this page or open elsewhere', () => {
    expect(leavesPageInApp(click(HERE), HERE)).toBe(false)
    expect(leavesPageInApp(click(`${HERE}#items`), HERE)).toBe(false)
    expect(leavesPageInApp(click('/admin/packs', { target: '_blank' }), HERE)).toBe(false)
    expect(leavesPageInApp(click('/admin/packs', { modified: true }), HERE)).toBe(false)
    expect(leavesPageInApp(click('/admin/packs', { button: 1 }), HERE)).toBe(false)
    expect(leavesPageInApp(click('/admin/export.json', { download: true }), HERE)).toBe(false)
  })

  it('leaves other origins to the browser prompt (beforeunload)', () => {
    expect(leavesPageInApp(click('https://example.org/'), HERE)).toBe(false)
  })

  it('treats target=_self like no target', () => {
    expect(leavesPageInApp(click('/admin/packs', { target: '_self' }), HERE)).toBe(true)
  })
})

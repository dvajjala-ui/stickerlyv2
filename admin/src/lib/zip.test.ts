import { describe, expect, it } from 'vitest'
import { readZip, safePath } from './zip'
import { deflated, makeZip } from './zipFixture'

const text = (s: string) => new TextEncoder().encode(s)
const all = () => true

describe('zip reader', () => {
  it('reads stored and deflated entries', async () => {
    const zip = makeZip([{ path: 'a/1.webp', data: text('one') }, { path: 'b.txt', packed: await deflated(text('two '.repeat(500))), method: 8, claims: 2000 }, { path: 'dir/', data: text('') }])
    const { entries, skipped } = await readZip(zip, all)
    expect(entries.map((e) => [e.path, new TextDecoder().decode(e.bytes)])).toEqual([['a/1.webp', 'one'], ['b.txt', 'two '.repeat(500)]])
    expect(skipped).toEqual([])
  })

  it('never follows a path out of the archive', async () => {
    expect(safePath('a\\b.webp')).toBe('a/b.webp')
    for (const bad of ['../x.webp', 'a/../../x.webp', '/etc/x.webp', 'C:\\x.webp', 'a\\..\\x.webp', 'a\nb.webp']) expect(safePath(bad)).toBeNull()
    const { entries, skipped } = await readZip(makeZip([{ path: '../x.webp', data: text('x') }, { path: 'ok.webp', data: text('y') }]), all)
    expect(entries.map((e) => e.path)).toEqual(['ok.webp'])
    expect(skipped).toEqual(['../x.webp'])
  })

  it('stops a file that unpacks to more than it claims, and skips one that claims too much', async () => {
    const bomb = await deflated(new Uint8Array(5_000_000))
    await expect(readZip(makeZip([{ path: 'x.webp', packed: bomb, method: 8, claims: 1000 }]), all)).rejects.toThrow(/damaged/)
    const { entries, skipped } = await readZip(makeZip([{ path: 'x.webp', packed: bomb, method: 8, claims: 50_000_000 }]), all)
    expect([entries.length, skipped]).toEqual([0, ['x.webp']])
    const big = await deflated(new Uint8Array(9_000_000))
    const many = Array.from({ length: 25 }, (_, i) => ({ path: `${i}.webp`, packed: big, method: 8, claims: 9_000_000 }))
    await expect(readZip(makeZip(many), all)).rejects.toThrow(/200 MB/)
  })

  it('says what is wrong with an archive it cannot read', async () => {
    await expect(readZip(new Blob([text('not a zip')]), all)).rejects.toThrow(/not a zip/)
    await expect(readZip(makeZip([{ path: 'x', data: text('x'), flags: 1 }]), all)).rejects.toThrow(/password/)
    await expect(readZip(makeZip([{ path: 'x', data: text('x'), method: 99 }]), all)).rejects.toThrow(/compression/)
    await expect(readZip(makeZip(Array.from({ length: 1001 }, (_, i) => ({ path: `${i}`, data: text('') }))), all)).rejects.toThrow(/more than 1000/)
    const whole = new Uint8Array(await makeZip([{ path: 'x', data: text('x'.repeat(100)) }]).arrayBuffer())
    await expect(readZip(new Blob([whole.slice(60)]), all)).rejects.toThrow(/damaged/)
  })
})

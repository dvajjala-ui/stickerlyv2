// The few checks intake.test.ts uses, on Node's own assert, so the backend's tests need nothing installed.
import assert from 'node:assert/strict'

export const expect = (got) => ({
  toBe: (want) => assert.ok(Object.is(got, want), `${String(got)} is not ${String(want)}`),
  toBeNull: () => assert.equal(got, null),
  toEqual: (want) => assert.deepEqual(plain(got), plain(want)),
  toMatchObject: (want) => assert.deepEqual(plain(Object.fromEntries(Object.keys(want).map((k) => [k, got[k]]))), plain(want)),
  toBeInstanceOf: (type) => assert.ok(got instanceof type),
  toBeGreaterThan: (want) => assert.ok(got > want),
  toThrow: (type) => assert.throws(got, type),
  not: { toHaveProperty: (key) => assert.ok(!(key in got)) },
  rejects: { toBeInstanceOf: (type) => assert.rejects(got, type), toThrow: (type) => assert.rejects(got, type) },
})

/** A field that is undefined counts as not there. */
const plain = (v) => (v && typeof v === 'object' && Object.getPrototypeOf(v) === Object.prototype
  ? Object.fromEntries(Object.entries(v).filter(([, x]) => x !== undefined).map(([k, x]) => [k, plain(x)])) : v)

// contracts/intake.json is what a collector is told. The intake function must accept exactly that.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { decodeBase64, parseIntakeBody, parseQueueAction, sniffMedia, sourceRow } from '../functions/intake/lib.ts'

const contract = JSON.parse(readFileSync(new URL('../../../contracts/intake.json', import.meta.url), 'utf8'))
const { sample, picture } = contract

test('the sample is accepted, and its source stays with it', () => {
  assert.deepEqual(Object.keys(sample).sort(), Object.keys(picture).sort(), 'the sample shows every field')
  const parsed = parseIntakeBody(sample)
  assert.ok(parsed.ok, JSON.stringify(parsed))
  assert.equal(sniffMedia(decodeBase64(parsed.value.base64)).mime, sample.mime)
  const row = sourceRow({ sha256: 'a'.repeat(64), path: 'x', mime: sample.mime, bytes: 1, probe: { width: 1, height: 1, frames: null }, input: parsed.value })
  for (const name of ['site', 'source_url', 'page_url', 'author', 'license', 'collector']) assert.equal(row[name], sample[name], name)
  assert.equal(row.topic_hint, sample.topic)
  assert.equal(row.status, 'new')
})

test('a field is required exactly when the contract says so', () => {
  for (const [name, { required }] of Object.entries(picture)) {
    const { [name]: _left, ...rest } = sample
    assert.equal(parseIntakeBody(rest).ok, !required, name)
  }
})

test('the two job actions are known, any other is refused', () => {
  const worker_id = '00000000-0000-4000-8000-000000000001'
  for (const action of contract.job_actions) {
    const answer = parseQueueAction({ action, worker_id })
    assert.ok(answer.ok || answer.field !== 'action', action)
  }
  assert.equal(parseQueueAction({ action: 'publish', worker_id }).field, 'action')
})

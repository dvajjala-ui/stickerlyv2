// For test_db_backup.py only: the in-process Postgres of backend/supabase/test behind a local port, so that the real script can use it
// through the real psycopg. One database per port, one connection at a time. Prints its ports as one line of JSON; ends when stdin closes.
//   node pglite_server.mjs <first migration>: [every migration applied, only what Supabase itself provides]
import { createServer } from 'node:net'
import { project } from '../../backend/supabase/test/project.mjs'

const full = await project()
let blank
await project({ name: process.argv[2], seed: (db) => { blank = db; throw new Error('enough') } }).catch((error) => {
  if (!blank) throw error
})

const message = (type, body) => {
  const head = Buffer.alloc(5)
  head.write(type)
  head.writeInt32BE(body.length + 4, 1)
  return Buffer.concat([head, body])
}
const text = (value) => Buffer.from(value + '\0')

function serve(db) {
  const server = createServer((socket) => {
    let waiting = Buffer.alloc(0)
    let batch = []
    let started = false
    let work = Promise.resolve()
    const copying = { now: false }
    const read = async () => {
      for (;;) {
        const at = started ? 1 : 0
        if (waiting.length < at + 4) return
        const size = waiting.readInt32BE(at) + at
        if (waiting.length < size) return
        const part = waiting.subarray(0, size)
        waiting = waiting.subarray(size)
        if (!started) {
          const code = part.readInt32BE(4)
          if (code === 80877103 || code === 80877104) { socket.write('N'); continue }   // no TLS here
          started = true
          const settings = { server_version: '17.0', client_encoding: 'UTF8', standard_conforming_strings: 'on', DateStyle: 'ISO, MDY', TimeZone: 'UTC', integer_datetimes: 'on' }
          socket.write(Buffer.concat([message('R', Buffer.alloc(4)),
            ...Object.entries(settings).map(([k, v]) => message('S', Buffer.concat([text(k), text(v)]))), message('Z', Buffer.from('I'))]))
          continue
        }
        const type = String.fromCharCode(part[0])
        if (type === 'X') { socket.end(); return }
        batch.push(part)
        // PGlite wants a whole "copy from stdin" in one go, so the go-ahead comes from here and the rows are collected.
        const copy = type === 'Q' && /^copy [^(]+\((.*)\) from stdin/i.exec(part.subarray(5, -1).toString())
        if (copy) {
          const columns = copy[1].split(',').length
          const body = Buffer.alloc(3 + 2 * columns)
          body.writeInt16BE(columns, 1)
          socket.write(message('G', body))
          copying.now = true
        } else if ('QS'.includes(type) || (copying.now && 'cf'.includes(type))) {
          const bytes = Buffer.concat(batch)
          batch = []
          const answer = Buffer.from(await db.execProtocolRaw(bytes))
          // The client has had the go-ahead (G) already.
          socket.write(copying.now && answer[0] === 71 ? answer.subarray(answer.readInt32BE(1) + 1) : answer)
          copying.now = false
        }
      }
    }
    socket.on('data', (data) => {
      work = work.then(() => { waiting = Buffer.concat([waiting, data]); return read() }).catch((error) => { console.error(error); socket.destroy() })
    })
    socket.on('error', () => {})
  })
  return new Promise((done) => server.listen(0, '127.0.0.1', () => done(server.address().port)))
}

console.log(JSON.stringify([await serve(full), await serve(blank)]))
process.stdin.resume().on('end', () => process.exit(0))

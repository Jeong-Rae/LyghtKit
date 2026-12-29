import assert from 'node:assert/strict'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { readSnapshot, saveSnapshot } from './snapshots.ts'

test('preserves original bytes and rejects invalid input without printing secrets', t => {
  const dir = mkdtempSync(join(tmpdir(), 'cam-test-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  const path = join(dir, 'account')
  const snapshot = {
    id: 'one',
    auth: Buffer.from('{ "tokens": { "account_id": "one" } }\n'),
    config: Buffer.from('# 설정\r\n[projects."/a.b"]\r\nargs = ["a",\n "b"]\r\n'),
  }
  saveSnapshot(path, snapshot, true)
  assert.deepEqual(readSnapshot(path), snapshot)
  for (const invalid of ['x = "secret"\nx = 1', '[secret', Buffer.from([35, 255])]) {
    writeFileSync(join(path, 'config.toml'), invalid)
    assert.throws(() => readSnapshot(path), { message: 'Invalid config.toml.' })
  }
  saveSnapshot(path, snapshot)
  assert.deepEqual(readFileSync(join(path, 'config.toml')), snapshot.config)
  writeFileSync(join(path, 'auth.json'), '{"secret":')
  assert.throws(() => readSnapshot(path), { message: 'Invalid Codex account credentials.' })
})

import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { readSnapshot, saveSnapshot } from './snapshots.ts'

test('registers, lists and switches accounts in an isolated Codex home', t => {
  const home = mkdtempSync(join(tmpdir(), 'cam home-'))
  t.after(() => rmSync(home, { recursive: true, force: true }))
  const root = join(home, 'cam', 'accounts')
  function run(command: string, input = '', status = 0) {
    const result = spawnSync(process.execPath, [join(import.meta.dirname, 'cam.ts'), command], {
      input, encoding: 'utf8', env: { ...process.env, CODEX_HOME: home, PATH: home },
    })
    assert.equal(result.status, status, result.stderr)
    return status ? result.stderr : result.stdout
  }
  function login(id: string, token: string) {
    saveSnapshot(home, {
      id, auth: Buffer.from(JSON.stringify({ tokens: { account_id: id, token } })),
      config: Buffer.from('model = "' + token + '"'),
    })
    return readSnapshot(home)
  }

  assert.match(run('list'), /No accounts/)
  const first = login('a', 'original')
  assert.match(run('add', '../bad\n', 1), /Invalid/)
  assert.match(run('add', 'CON\n', 1), /Reserved/)
  run('add', 'alpha\n')
  assert.match(run('add', 'duplicate\n', 1), /already registered/)
  login('b', 'old')
  assert.match(run('switch', '1\n', 1), /not registered/)
  run('add', 'beta\n')
  const refreshed = login('b', 'new')
  assert.equal(run('list'), '  alpha\n* beta\n')
  run('switch', '\n')
  run('switch', '2\n')
  assert.match(run('switch', '1\n', 1), /not found/)
  assert.deepEqual(readSnapshot(home), refreshed)
  const windows = process.platform === 'win32'
  const codex = join(home, windows ? 'codex.cmd' : 'codex')
  writeFileSync(codex, windows
    ? '@echo off\r\necho %*>"%CODEX_HOME%\\args"\r\n'
    : '#!/bin/sh\necho "$@" > "$CODEX_HOME/args"\n', { mode: 0o700 })
  run('switch', 'x\n3\n1\n')
  assert.equal(readFileSync(join(home, 'args'), 'utf8').trim(), 'app-server daemon restart')
  assert.deepEqual(readSnapshot(home), first)
  assert.deepEqual(readSnapshot(join(root, 'beta')), refreshed)
  writeFileSync(codex, windows ? '@exit /b 1\r\n' : '#!/bin/sh\nexit 1\n')
  assert.match(run('switch', '2\n', 1), /files switched/)
  assert.deepEqual(readSnapshot(home), refreshed)
  mkdirSync(join(home, 'cam', '.lock'))
  assert.match(run('list', '', 1), /locked/)
})

import { mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { parse } from './vendor/smol-toml/parse.js'

export type Snapshot = { id: string, auth: Buffer, config: Buffer }

export function readSnapshot(directory: string): Snapshot {
  const auth = readFileSync(join(directory, 'auth.json'))
  const config = readFileSync(join(directory, 'config.toml'))
  // Parser diagnostics may include credentials or inline secrets.
  let id: unknown
  try {
    id = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(auth))?.tokens?.account_id
  } catch {
    throw new Error('Invalid Codex account credentials.')
  }
  if (typeof id !== 'string' || !id.trim()) throw new Error('Missing Codex account ID.')
  try {
    parse(new TextDecoder('utf-8', { fatal: true }).decode(config))
  } catch {
    throw new Error('Invalid config.toml.')
  }
  return { id, auth, config }
}

export function saveSnapshot(directory: string, snapshot: Snapshot, create = false) {
  const staging = mkdtempSync(join(create ? dirname(directory) : directory, '.cam-'))
  try {
    const files = ['config.toml', 'auth.json']
    for (const file of files) {
      writeFileSync(join(staging, file), file === 'auth.json' ? snapshot.auth : snapshot.config,
        { mode: 0o600, flush: true })
    }
    if (create) {
      renameSync(staging, directory)
    } else {
      for (const file of files) renameSync(join(staging, file), join(directory, file))
    }
  } finally {
    rmSync(staging, { recursive: true, force: true })
  }
}

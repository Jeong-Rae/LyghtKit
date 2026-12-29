#!/usr/bin/env node
import { spawnSync } from 'node:child_process'
import { accessSync, constants, existsSync, mkdirSync, readdirSync, rmdirSync, statSync } from 'node:fs'
import { homedir } from 'node:os'
import { delimiter, join, resolve } from 'node:path'
import { createInterface } from 'node:readline'
import { readSnapshot, saveSnapshot } from './snapshots.ts'

const home = resolve((process.env.CODEX_HOME || '~/.codex').replace(/^~(?=[/\\]|$)/, () => homedir()))
const root = join(home, 'cam', 'accounts')
type Account = { name: string, path: string, id: string }

function accounts(): Account[] {
  return readdirSync(root, { withFileTypes: true })
    .filter(entry => entry.isDirectory() && !entry.name.startsWith('.'))
    .map(entry => entry.name).sort()
    .map(name => {
      const path = join(root, name)
      return { name, path, id: readSnapshot(path).id }
    })
}

function matching(all: Account[], id: string) {
  const matches = all.filter(account => account.id === id)
  if (matches.length > 1) throw new Error('Multiple accounts share the same identity.')
  return matches[0]
}

function locked<T>(action: () => T): T {
  const lock = join(home, 'cam', '.lock')
  try {
    mkdirSync(lock, { mode: 0o700 })
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === 'EEXIST') throw new Error('cam is locked.')
    throw error
  }
  try {
    return action()
  } finally {
    rmdirSync(lock)
  }
}

async function prompt(message: string, valid: (value: string) => boolean) {
  const input = createInterface({ input: process.stdin, output: process.stdout })
  try {
    process.stdout.write(message)
    for await (const line of input) {
      const value = line.trim()
      if (!value || valid(value)) return value
      process.stdout.write(message)
    }
    process.exitCode = 130
    return ''
  } finally {
    input.close()
  }
}

function add(name: string) {
  if (!/^[a-z0-9][a-z0-9_-]{0,63}$/i.test(name)) throw new Error('Invalid account name.')
  if (/^(con|prn|aux|nul|com[1-9]|lpt[1-9])$/i.test(name)) throw new Error('Reserved account name.')
  const path = join(root, name)
  if (existsSync(path)) throw new Error('Account already exists: ' + name)
  const current = readSnapshot(home)
  const existing = matching(accounts(), current.id)
  if (existing) throw new Error('Account already registered: ' + existing.name)
  saveSnapshot(path, current, true)
  console.log('Added ' + name + '.')
}

function codexExecutable() {
  const names = process.platform === 'win32' ? ['codex.exe', 'codex.cmd', 'codex.bat'] : ['codex']
  for (const dir of (process.env.PATH || '').split(delimiter).filter(Boolean)) {
    for (const name of names) {
      const path = resolve(dir, name)
      try {
        accessSync(path, constants.X_OK)
        if (statSync(path).isFile()) return path
      } catch {
        // Continue searching PATH.
      }
    }
  }
  throw new Error('Codex executable not found.')
}

function switchAccount(active: Account, selected: Account) {
  const executable = codexExecutable()
  // Codex may refresh tokens while the user chooses an account.
  const all = accounts()
  const current = readSnapshot(home)
  if (current.id !== active.id || matching(all, current.id)?.name !== active.name ||
      matching(all, selected.id)?.name !== selected.name) {
    throw new Error('Account identity mismatch.')
  }
  const target = readSnapshot(selected.path)
  if (target.id !== selected.id) throw new Error('Account identity mismatch.')
  saveSnapshot(active.path, current)
  try {
    saveSnapshot(home, target)
  } catch (error) {
    saveSnapshot(home, current)
    throw error
  }
  const wrapper = process.platform === 'win32' && /\.(cmd|bat)$/i.test(executable)
  const args = ['app-server', 'daemon', 'restart']
  const restart = spawnSync(wrapper ? (process.env.ComSpec || 'cmd.exe') : executable,
    wrapper ? ['/d', '/v:off', '/s', '/c', '""%CAM_CODEX%" app-server daemon restart"'] : args, {
      env: { ...process.env, CODEX_HOME: home, CAM_CODEX: executable },
      stdio: 'inherit',
      windowsVerbatimArguments: wrapper,
    })
  if (restart.status !== 0) throw new Error('Account files switched, but Codex daemon restart failed.')
  console.log('Switched to ' + selected.name + '.')
}

function display(select: boolean) {
  const all = accounts()
  if (!all.length) {
    console.log('No accounts registered.')
    return
  }
  let active: Account | undefined
  try {
    active = matching(all, readSnapshot(home).id)
  } catch (error) {
    if (select || (error as NodeJS.ErrnoException).code !== 'ENOENT') throw error
  }
  if (select && !active) throw new Error('Current account is not registered. Run cam add first.')
  all.forEach((account, index) => {
    const marker = account === active ? '*' : ' '
    console.log(marker + ' ' + (select ? '[' + (index + 1) + '] ' : '') + account.name)
  })
  return { all, active }
}

async function main(args: string[]) {
  const [command] = args
  if (args.length !== 1 || !['list', 'add', 'switch'].includes(command)) {
    console.log('Usage: cam list | add | switch')
    if (!['-h', '--help'].includes(command)) process.exitCode = 2
    return
  }
  mkdirSync(root, { recursive: true, mode: 0o700 })
  if (command === 'add') {
    const name = await prompt('Account name: ', () => true)
    if (name) locked(() => add(name))
    return
  }
  const menu = locked(() => display(command === 'switch'))
  if (command !== 'switch' || !menu?.active) return
  const { all, active } = menu
  const choice = await prompt('Select account (Enter to cancel): ',
    value => /^\d+$/.test(value) && Number(value) >= 1 && Number(value) <= all.length)
  const selected = all[Number(choice) - 1]
  if (selected && selected !== active) locked(() => switchAccount(active, selected))
}

try {
  await main(process.argv.slice(2))
} catch (error) {
  console.error('cam:', error instanceof Error ? error.message : 'Unexpected error.')
  process.exitCode = 1
}

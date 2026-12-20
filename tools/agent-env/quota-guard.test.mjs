import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { readWindow, blockingReason, hookResult, interruptActive, readMinimumRemaining } from './quota-guard.mjs';

const limit = (usedPercent, windowDurationMins = 300) => ({
    usedPercent, windowDurationMins, resetsAt: 1800000000,
});

test('5-hour window uses codex bucket and duration, not primary/weekly position', () => {
    const result = {
        rateLimits: { limitId: 'other', primary: limit(100) },
        rateLimitsByLimitId: { codex: { primary: limit(99, 10080), secondary: limit(94) } },
    };
    assert.equal(readWindow(result).remaining, 6);
});

test('exactly five percent and below are blocked; six percent is allowed', async () => {
    for (const [used, blocked] of [[94, false], [95, true], [100, true]]) {
        const window = readWindow({ rateLimits: { primary: limit(used) } });
        assert.equal(!!blockingReason(window, 5), blocked);
        assert.equal((await hookResult(async () => window, () => 5)).decision === 'block', blocked);
    }
});

test('missing/invalid 5-hour quota and query failure fail closed', async () => {
    for (const result of [
        { rateLimits: { primary: limit(95, 10080) } },
        { rateLimits: { limitId: 'other', primary: limit(95) } },
        { rateLimits: { primary: limit(null) } },
    ]) {
        assert.equal((await hookResult(async () => readWindow(result), () => 5)).decision, 'block');
    }
    assert.equal((await hookResult(async () => { throw new Error('timeout'); }, () => 5)).decision, 'block');
});

test('only active turns in the connected server are interrupted', async () => {
    const interrupted = [];
    const rpc = {
        async request(method, params) {
            switch (method) {
                case 'thread/loaded/list': return { data: ['active', 'idle', 'starting'] };
                case 'thread/read':
                    return { thread: { status: { type: params.threadId === 'idle' || params.includeTurns ? 'idle' : 'active' } } };
                case 'thread/turns/list':
                    return { data: params.threadId === 'active' ? [{ id: 'turn', status: 'inProgress' }] : [] };
                case 'turn/interrupt': interrupted.push(params); return {};
                default: throw new Error(method);
            }
        },
    };
    await interruptActive(rpc);
    assert.deepEqual(interrupted, [{ threadId: 'active', turnId: 'turn' }]);
});

test('registration preserves existing hooks and is idempotent', () => {
    const home = mkdtempSync(join(tmpdir(), 'quota-guard-test-'));
    try {
        const path = join(home, 'hooks.json');
        const existing = { matcher: 'Bash', hooks: [{ type: 'command', command: 'existing' }] };
        writeFileSync(path, JSON.stringify({ description: 'existing', hooks: { PreToolUse: [existing] } }));
        const register = () => {
            const result = spawnSync(process.execPath, [new URL('./register-quota-guard.mjs', import.meta.url).pathname], {
                env: { ...process.env, CODEX_HOME: home }, encoding: 'utf8',
            });
            assert.equal(result.status, 0, result.stderr);
        };
        register();
        const contents = readFileSync(path, 'utf8');
        const config = JSON.parse(contents);
        assert.equal(config.description, 'existing');
        assert.deepEqual(config.hooks.PreToolUse[0], existing);
        assert.equal(config.hooks.PreToolUse.length, 2);
        assert.equal(config.hooks.UserPromptSubmit.length, 1);
        register();
        assert.equal(readFileSync(path, 'utf8'), contents);
    } finally {
        rmSync(home, { recursive: true, force: true });
    }
});

test('hook reads quota via the stdio handshake and does not close stdin prematurely', () => {
    const dir = mkdtempSync(join(tmpdir(), 'quota-guard-codex-'));
    try {
        const codex = join(dir, 'codex');
        writeFileSync(codex, `#!/usr/bin/env node
const { createInterface } = require('node:readline');
let ready = false;
createInterface({ input: process.stdin }).on('line', line => {
    const msg = JSON.parse(line);
    if (msg.method === 'initialize') console.log(JSON.stringify({ id: msg.id, result: {} }));
    else if (msg.method === 'initialized') ready = true;
    else if (msg.method === 'account/rateLimits/read' && ready) {
        setTimeout(() => console.log(JSON.stringify({ id: msg.id, result: {
            rateLimits: { primary: { usedPercent: 95, windowDurationMins: 300 } }
        } })), 30);
    }
});
`, { mode: 0o755 });
        const guard = new URL('./quota-guard.mjs', import.meta.url).pathname;
        const run = () => spawnSync(process.execPath, [guard, '--hook'], {
            input: '{}', env: { ...process.env, PATH: dir + ':' + process.env.PATH, CODEX_HOME: dir, LYGHTKIT_QUOTA_GUARD: '1' },
            encoding: 'utf8', timeout: 5000,
        });
        const initial = run();
        assert.equal(initial.status, 0, initial.stderr);
        assert.equal(JSON.parse(initial.stdout).decision, 'block');
        const file = join(dir, 'config.toml');
        writeFileSync(file, '[quota]\nmin_remaining_percent = 4\n');
        const allowed = run();
        assert.equal(allowed.status, 0, allowed.stderr);
        assert.deepEqual(JSON.parse(allowed.stdout), {});
        writeFileSync(file, '[quota]\nmin_remaining_percent = 6\n');
        const blocked = run();
        assert.equal(blocked.status, 0, blocked.stderr);
        assert.match(JSON.parse(blocked.stdout).reason, /minimum reserve: 6%/);
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

test('an unidentifiable active turn causes the watchdog to fail closed', async () => {
    const rpc = {
        async request(method) {
            if (method === 'thread/loaded/list') return { data: ['active'] };
            if (method === 'thread/read') return { thread: { status: { type: 'active' }, turns: [] } };
            if (method === 'thread/turns/list') return { data: [] };
            throw new Error(method);
        },
    };
    await assert.rejects(interruptActive(rpc), /Cannot identify an active turn/);
});

test('config defaults to 5, accepts percentages and reloads changes', () => {
    const dir = mkdtempSync(join(tmpdir(), 'quota-guard-config-'));
    try {
        const file = join(dir, 'config.toml');
        assert.equal(readMinimumRemaining(file), 5);
        for (const value of [0, 7.5, 100]) {
            writeFileSync(file, `[quota]\nmin_remaining_percent = ${value} # reserve\n`);
            assert.equal(readMinimumRemaining(file), value);
        }
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

test('invalid config fails closed before making a quota request', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'quota-guard-invalid-'));
    try {
        const file = join(dir, 'config.toml');
        for (const raw of ['[quota', 'quota = 5', '[quota]\nmin_remaining_percent = true',
            '[quota]\nmin_remaining_percent = "5"', '[quota]\nmin_remaining_percent = -1',
            '[quota]\nmin_remaining_percent = 101', '[quota]\nmin_remaining_percent = nan']) {
            writeFileSync(file, raw);
            assert.throws(() => readMinimumRemaining(file));
            let queried = false;
            const result = await hookResult(async () => { queried = true; return { remaining: 100 }; },
                () => readMinimumRemaining(file));
            assert.equal(result.decision, 'block');
            assert.equal(queried, false);
        }
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

test('TOML supports existing sections, quoted keys, inline tables and dotted keys', () => {
    const dir = mkdtempSync(join(tmpdir(), 'quota-guard-toml-'));
    try {
        const file = join(dir, 'config.toml');
        for (const [raw, value] of [
            ['model = "gpt-test"\n[other]\nkey = "value"\n', 5],
            ['[quota]\nother = true\n', 5],
            ['["quota"]\n"min_remaining_percent" = 12 # reserve\n', 12],
            ['quota = { min_remaining_percent = 17 }\n', 17],
            ['quota.min_remaining_percent = 20\n', 20],
            ['description = """\n[quota]\nmin_remaining_percent = 99\n"""\n', 5],
        ]) {
            writeFileSync(file, raw);
            assert.equal(readMinimumRemaining(file), value);
        }
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

test('registration preserves TOML, migrates previous JSON setting, and does not duplicate the table', () => {
    const dir = mkdtempSync(join(tmpdir(), 'quota-guard-register-'));
    try {
        const file = join(dir, 'config.toml');
        const original = '# keep comments\nmodel = "gpt-test"\n[features]\ntest = true\n';
        writeFileSync(file, original);
        writeFileSync(join(dir, 'quota-guard.json'), '{"min_remaining_percent": 9}');
        const register = () => {
            const result = spawnSync('python3', [new URL('./lyghtkit-quota-config.py', import.meta.url).pathname,
                'register', file], { encoding: 'utf8' });
            assert.equal(result.status, 0, result.stderr);
        };
        register();
        const contents = readFileSync(file, 'utf8');
        assert.ok(contents.startsWith(original));
        assert.equal(readMinimumRemaining(file), 9);
        assert.match(contents, /\[quota\]\nmin_remaining_percent = 9\n/);
        register();
        assert.equal(readFileSync(file, 'utf8'), contents);
        writeFileSync(file, 'quota = { min_remaining_percent = 21 }\n');
        register();
        assert.equal(readFileSync(file, 'utf8'), 'quota = { min_remaining_percent = 21 }\n');
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

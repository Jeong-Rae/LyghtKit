#!/usr/bin/env node
import { spawn } from 'node:child_process';
import { createHash, randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { homedir } from 'node:os';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { setTimeout as delay } from 'node:timers/promises';
import { pathToFileURL } from 'node:url';

const DEFAULT_MIN_REMAINING = 5;
const WINDOW_MINUTES = 300;
const RPC_TIMEOUT = 8_000;
const POLL_INTERVAL = 10_000;

export function readMinimumRemaining(
    file = join(process.env.CODEX_HOME || join(homedir(), '.codex'), 'quota-guard.json'),
) {
    let raw;
    try {
        raw = readFileSync(file, 'utf8');
    } catch (error) {
        if (error.code === 'ENOENT') return DEFAULT_MIN_REMAINING;
        throw new Error('Cannot read quota-guard.json');
    }
    let config;
    try { config = JSON.parse(raw); }
    catch { throw new Error('Invalid JSON in quota-guard.json'); }
    const value = config?.min_remaining_percent;
    if (!Number.isFinite(value) || value < 0 || value > 100) {
        throw new Error('quota-guard.json: min_remaining_percent must be a number between 0 and 100');
    }
    return value;
}

export function readWindow(result) {
    const bucket = result.rateLimitsByLimitId?.codex
        ?? (result.rateLimits?.limitId == null || result.rateLimits?.limitId === 'codex'
            ? result.rateLimits : null);
    const windows = [bucket?.primary, bucket?.secondary]
        .filter(window => window?.windowDurationMins === WINDOW_MINUTES);
    if (windows.length !== 1) throw new Error('5-hour Codex quota unavailable');
    const window = windows[0];
    if (!Number.isFinite(window.usedPercent) || window.usedPercent < 0) {
        throw new Error('Invalid quota percentage');
    }
    return { remaining: Math.max(0, 100 - window.usedPercent), resetsAt: window.resetsAt };
}

export function blockingReason(window, minRemaining = DEFAULT_MIN_REMAINING) {
    if (window.remaining > minRemaining) return null;
    const reset = Number.isFinite(window.resetsAt)
        ? ` (reset: ${new Date(window.resetsAt * 1000).toISOString()})` : '';
    return `[Quota Guard] 5h remaining: ${window.remaining}%; minimum reserve: ${minRemaining}%.${reset}`;
}

class Rpc {
    constructor(send, close) {
        this.send = send;
        this.closeTransport = close;
        this.nextId = 0;
        this.pending = new Map();
    }

    receive(raw) {
        let message;
        try { message = JSON.parse(raw); } catch { return; }
        const pending = this.pending.get(message.id);
        if (!pending || (!('result' in message) && !('error' in message))) return;
        this.pending.delete(message.id);
        clearTimeout(pending.timer);
        if ('error' in message) pending.reject(new Error('App Server rejected request'));
        else pending.resolve(message.result);
    }

    fail() {
        for (const pending of this.pending.values()) {
            clearTimeout(pending.timer);
            pending.reject(new Error('App Server disconnected'));
        }
        this.pending.clear();
    }

    request(method, params = {}) {
        const id = ++this.nextId;
        return new Promise((resolve, reject) => {
            const timer = setTimeout(() => {
                this.pending.delete(id);
                reject(new Error(`App Server timeout: ${method}`));
            }, RPC_TIMEOUT);
            this.pending.set(id, { resolve, reject, timer });
            try { this.send({ id, method, params }); }
            catch (error) {
                clearTimeout(timer);
                this.pending.delete(id);
                reject(error);
            }
        });
    }

    async initialize() {
        await this.request('initialize', {
            clientInfo: { name: 'lyghtkit_quota_guard', title: 'LyghtKit Quota Guard', version: '1.0.0' },
        });
        this.send({ method: 'initialized' });
    }

    close() {
        this.fail();
        this.closeTransport();
    }
}

function stopChild(child, group = false) {
    if (!child?.pid || child.exitCode !== null || child.signalCode !== null) return;
    try {
        if (group) process.kill(-child.pid, 'SIGTERM');
        else child.kill('SIGTERM');
    } catch (error) {
        if (error.code !== 'ESRCH') throw error;
    }
}

async function queryQuota() {
    const child = spawn('codex', ['app-server', '--listen', 'stdio://'], {
        stdio: ['pipe', 'pipe', 'ignore'], detached: true,
    });
    const lines = createInterface({ input: child.stdout });
    const rpc = new Rpc(
        message => child.stdin.write(JSON.stringify(message) + '\n'),
        () => { lines.close(); child.stdin.destroy(); child.stdout.destroy(); stopChild(child, true); },
    );
    lines.on('line', line => rpc.receive(line));
    child.on('error', () => rpc.fail());
    child.stdin.on('error', () => rpc.fail());
    child.on('exit', () => rpc.fail());
    try {
        await rpc.initialize();
        return readWindow(await rpc.request('account/rateLimits/read'));
    } finally {
        rpc.close();
    }
}

export async function hookResult(check = queryQuota, readMinimum = readMinimumRemaining) {
    let minRemaining;
    try { minRemaining = readMinimum(); }
    catch {
        return { decision: 'block', reason: '[Quota Guard] Invalid or unreadable quota-guard.json. Request blocked.' };
    }
    try {
        const reason = blockingReason(await check(), minRemaining);
        return reason ? { decision: 'block', reason } : {};
    } catch {
        return { decision: 'block', reason: '[Quota Guard] Cannot verify 5h quota. Request blocked.' };
    }
}

function freePort() {
    return new Promise((resolve, reject) => {
        const listener = createServer();
        listener.on('error', reject);
        listener.listen(0, '127.0.0.1', () => {
            const port = listener.address().port;
            listener.close(error => error ? reject(error) : resolve(port));
        });
    });
}

function openSocket(url, token) {
    return new Promise((resolve, reject) => {
        const socket = new WebSocket(url, { headers: { Authorization: `Bearer ${token}` } });
        const timer = setTimeout(() => {
            socket.close();
            reject(new Error('App Server connection timed out'));
        }, 1_000);
        socket.addEventListener('open', () => {
            clearTimeout(timer);
            resolve(socket);
        }, { once: true });
        socket.addEventListener('error', () => {
            clearTimeout(timer);
            reject(new Error('App Server connection failed'));
        }, { once: true });
    });
}

async function connect(server, url, token) {
    let socket;
    for (let attempt = 0; attempt < 30; attempt++) {
        if (server.exitCode !== null || server.signalCode !== null) break;
        try { socket = await openSocket(url, token); break; } catch { await delay(200); }
    }
    if (!socket) throw new Error('Cannot connect to guarded App Server; use a recent Codex CLI');
    const rpc = new Rpc(
        message => socket.send(JSON.stringify(message)), () => socket.close(),
    );
    socket.addEventListener('message', event => rpc.receive(event.data));
    socket.addEventListener('close', () => rpc.fail());
    socket.addEventListener('error', () => rpc.fail());
    try {
        await rpc.initialize();
        return rpc;
    } catch (error) {
        rpc.close();
        throw error;
    }
}

export async function interruptActive(rpc) {
    let cursor;
    do {
        const loaded = await rpc.request('thread/loaded/list', cursor ? { cursor } : {});
        for (const threadId of loaded.data) {
            const { thread } = await rpc.request('thread/read', { threadId });
            if (thread.status?.type !== 'active') continue;
            const { data } = await rpc.request('thread/turns/list', {
                threadId, limit: 1, sortDirection: 'desc', itemsView: 'notLoaded',
            });
            let turn = data.find(item => item.status === 'inProgress');
            if (!turn) {
                const { thread: current } = await rpc.request('thread/read', { threadId, includeTurns: true });
                if (current.status?.type !== 'active') continue;
                turn = current.turns?.find(item => item.status === 'inProgress');
            }
            if (!turn?.id) throw new Error('Cannot identify an active turn; stopping guarded session');
            try {
                await rpc.request('turn/interrupt', { threadId, turnId: turn.id });
            } catch (error) {
                const { thread: current } = await rpc.request('thread/read', { threadId });
                if (current.status?.type === 'active') throw error;
            }
        }
        cursor = loaded.nextCursor;
    } while (cursor);
}

async function monitor(rpc, signal) {
    let reported = null;
    while (!signal.aborted) {
        const window = await rpc.request('account/rateLimits/read').then(readWindow);
        const reason = blockingReason(window, readMinimumRemaining());
        if (reason) {
            if (reason !== reported) console.error('\n' + reason + ' Interrupting active turns.');
            await interruptActive(rpc);
        }
        reported = reason;
        try { await delay(POLL_INTERVAL, undefined, { signal }); }
        catch (error) { if (!signal.aborted) throw error; }
    }
}

async function launch(args) {
    if (args[0] === 'exec' || args[0] === 'e') {
        throw new Error('codex-guard supports interactive sessions only');
    }
    if (args.some(arg => arg === '--remote' || arg.startsWith('--remote=')
        || arg === '--remote-auth-token-env' || arg.startsWith('--remote-auth-token-env='))) {
        throw new Error('codex-guard owns the remote connection');
    }
    const port = await freePort();
    const url = `ws://127.0.0.1:${port}`;
    const token = randomBytes(32).toString('hex');
    const hash = createHash('sha256').update(token).digest('hex');
    const server = spawn('codex', [
        'app-server', '--listen', url, '--ws-auth', 'capability-token', '--ws-token-sha256', hash,
    ], { stdio: 'ignore', detached: true });
    server.on('error', () => {});
    let rpc, tui;
    const abort = new AbortController();
    const stop = () => {
        abort.abort();
        rpc?.close();
        stopChild(tui);
        stopChild(server, true);
    };
    process.once('SIGTERM', stop);
    process.once('SIGHUP', stop);
    try {
        rpc = await connect(server, url, token);
        const reason = blockingReason(readWindow(await rpc.request('account/rateLimits/read')), readMinimumRemaining());
        if (reason) throw new Error(reason);
        tui = spawn('codex', [
            '--remote', url, '--remote-auth-token-env', 'LYGHTKIT_GUARD_TOKEN', ...args,
        ], { stdio: 'inherit', env: { ...process.env, LYGHTKIT_GUARD_TOKEN: token } });
        const exit = new Promise((resolve, reject) => {
            tui.on('error', reject);
            tui.on('exit', (code, signal) => resolve(code ?? (signal ? 130 : 1)));
        });
        // If quota monitoring fails, close only this launcher-owned session/server.
        return await Promise.race([exit, monitor(rpc, abort.signal)]);
    } finally {
        stop();
        process.removeListener('SIGTERM', stop);
        process.removeListener('SIGHUP', stop);
    }
}

async function main(args) {
    const disabled = process.env.LYGHTKIT_QUOTA_GUARD === '0';
    if (args[0] === '--hook') {
        // Drain hook input without inspecting or logging the prompt.
        for await (const _ of process.stdin) {}
        console.log(JSON.stringify(disabled ? {} : await hookResult()));
        return 0;
    }
    if (args[0] === '--status') {
        const min_remaining_percent = readMinimumRemaining();
        const window = await queryQuota();
        console.log(JSON.stringify({ ...window, min_remaining_percent }));
        return blockingReason(window, min_remaining_percent) ? 2 : 0;
    }
    if (disabled) throw new Error('Quota Guard disabled; use codex directly');
    return await launch(args);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    try { process.exitCode = await main(process.argv.slice(2)); }
    catch (error) {
        console.error('[Quota Guard] ' + error.message);
        process.exitCode = 1;
    }
}

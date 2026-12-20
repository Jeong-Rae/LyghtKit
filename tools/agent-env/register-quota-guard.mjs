import { existsSync, readFileSync, writeFileSync, renameSync, unlinkSync } from 'node:fs';
import { join } from 'node:path';
import { randomBytes } from 'node:crypto';

const target = join(process.env.CODEX_HOME, 'hooks.json');
const config = existsSync(target) ? JSON.parse(readFileSync(target, 'utf8')) : {};
const command = '"$HOME/.local/bin/codex-guard" --hook';
config.hooks ??= {};
for (const event of ['UserPromptSubmit', 'PreToolUse']) {
    const groups = config.hooks[event] ??= [];
    if (!groups.some(group => group.hooks?.some(hook => hook.command === command))) {
        groups.push({
            ...(event === 'PreToolUse' ? { matcher: '.*' } : {}),
            hooks: [{ type: 'command', command, timeout: 30, statusMessage: 'Checking Codex quota' }],
        });
    }
}
const temp = target + '.' + randomBytes(8).toString('hex') + '.tmp';
try {
    writeFileSync(temp, JSON.stringify(config, null, 2) + '\n', { mode: 0o600, flag: 'wx' });
    renameSync(temp, target);
} finally {
    if (existsSync(temp)) unlinkSync(temp);
}

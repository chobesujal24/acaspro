import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

test('vendored upstream assets, static references and injection sources are intact', () => {
    const output = execFileSync(process.execPath, ['scripts/verify_assets.mjs'], {
        cwd: root,
        encoding: 'utf8'
    });
    assert.match(output, /Asset verification OK/);
    assert.match(output, /static references/);
});

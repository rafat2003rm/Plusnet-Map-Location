import { spawn, spawnSync } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const tscBin = path.join(root, 'node_modules', 'typescript', 'bin', 'tsc');

// 1. Compile the TypeScript API server to dist-server/.
const build = spawnSync(process.execPath, [tscBin, '-p', path.join(root, 'server', 'tsconfig.json')], {
  stdio: 'inherit',
  cwd: root,
});
if (build.status !== 0) {
  process.exit(build.status ?? 1);
}

// 2. Start the API server (default http://127.0.0.1:8787).
const child = spawn(process.execPath, [path.join(root, 'dist-server', 'server', 'index.js')], {
  stdio: 'inherit',
  cwd: root,
  env: process.env,
});

child.on('exit', (code, signal) => {
  if (signal) process.exit(0);
  process.exit(code ?? 0);
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => {
    if (!child.killed) child.kill();
  });
}

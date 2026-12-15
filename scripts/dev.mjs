import { spawn } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const viteBin = path.join(root, 'node_modules', 'vite', 'bin', 'vite.js');

// API server on http://127.0.0.1:8787 (builds the server, then runs it).
const server = spawn(process.execPath, [path.join(root, 'scripts', 'dev-server.mjs')], {
  stdio: 'inherit',
  cwd: root,
  env: process.env,
});

// Vite dev server on http://localhost:5173 — proxies /api to the API server.
const client = spawn(process.execPath, [viteBin], {
  stdio: 'inherit',
  cwd: root,
  env: process.env,
});

let shuttingDown = false;
function stopAll(code) {
  if (shuttingDown) return;
  shuttingDown = true;
  if (!client.killed) client.kill();
  if (!server.killed) server.kill();
  process.exit(code);
}

for (const [name, child] of [
  ['server', server],
  ['client', client],
]) {
  child.on('exit', (code, signal) => {
    if (shuttingDown) return;
    console.error(`[dev] ${name} exited unexpectedly (${signal ?? code ?? 'unknown'}).`);
    stopAll(code ?? 1);
  });
  child.on('error', (error) => {
    console.error(`[dev] failed to start ${name}: ${error.message}`);
    stopAll(1);
  });
}

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => stopAll(0));
}

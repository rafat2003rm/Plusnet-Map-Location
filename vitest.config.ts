import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    // Pure-logic and service tests run in node (fake-indexeddb harness);
    // component tests opt into jsdom per-file with a pragma comment.
    // The threads pool avoids fork() limitations in some WSL setups.
    environment: 'node',
    pool: 'threads',
    setupFiles: ['src/test-utils/setupIndexedDb.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    testTimeout: 20_000,
    hookTimeout: 20_000,
  },
});

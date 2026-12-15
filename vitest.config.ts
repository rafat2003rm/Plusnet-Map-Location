import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    // Pure-logic and component tests run in node with per-file jsdom pragmas;
    // server integration tests use the default node environment.
    environment: 'node',
    include: ['src/**/*.test.{ts,tsx}', 'tests/**/*.test.ts'],
    testTimeout: 20_000,
    hookTimeout: 20_000,
  },
});

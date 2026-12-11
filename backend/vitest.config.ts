import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    include: ['test/**/*.test.ts'],
    // Each test file spins up its own in-memory PGlite, so files can run in parallel.
    testTimeout: 20_000,
    hookTimeout: 60_000,
  },
});

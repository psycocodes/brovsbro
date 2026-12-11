import { defineConfig } from 'drizzle-kit';

// `npm run db:generate` diffs src/db/schema.ts against ./drizzle and writes a new SQL migration.
// Migrations are applied by src/db/migrate.ts (on server boot, or `npm run db:migrate`).
export default defineConfig({
  dialect: 'postgresql',
  schema: './src/db/schema.ts',
  out: './drizzle',
});

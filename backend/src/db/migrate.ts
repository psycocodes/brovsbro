import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { GAMES } from '../config/games.js';
import type { Db } from './client.js';
import { games } from './schema.js';
import { sql } from 'drizzle-orm';

/** ./drizzle at the backend root; two levels up from both src/db and dist/db. */
const migrationsFolder = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../drizzle');

/** Applies pending migrations, then syncs the games catalog rows. Idempotent. */
export async function runMigrations(db: Db, driver: 'pglite' | 'node-postgres'): Promise<void> {
  if (driver === 'pglite') {
    const { migrate } = await import('drizzle-orm/pglite/migrator');
    await migrate(db as never, { migrationsFolder });
  } else {
    const { migrate } = await import('drizzle-orm/node-postgres/migrator');
    await migrate(db as never, { migrationsFolder });
  }
  await syncGames(db);
}

/** Upserts config/games.ts into the `games` table so foreign keys have targets. */
export async function syncGames(db: Db): Promise<void> {
  await db
    .insert(games)
    .values(GAMES.map((g) => ({ id: g.id, name: g.name })))
    .onConflictDoUpdate({ target: games.id, set: { name: sql`excluded.name` } });
}

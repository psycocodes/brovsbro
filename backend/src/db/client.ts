import { mkdirSync } from 'node:fs';
import path from 'node:path';
import type { PgDatabase, PgQueryResultHKT } from 'drizzle-orm/pg-core';
import type { Env } from '../config/env.js';
import { runMigrations } from './migrate.js';
import * as schema from './schema.js';

/** Driver-agnostic Drizzle handle: node-postgres in production, PGlite in dev/tests. */
export type Db = PgDatabase<PgQueryResultHKT, typeof schema>;

export interface DbHandle {
  db: Db;
  /** Applies pending SQL migrations from ./drizzle. */
  migrate(): Promise<void>;
  close(): Promise<void>;
}

/**
 * Opens a database from env: `DATABASE_URL` -> node-postgres, otherwise PGlite stored in
 * `DATA_DIR/pglite`. Pass `{ memory: true }` for a throwaway in-memory PGlite (tests).
 */
export async function createDb(
  env: Pick<Env, 'DATABASE_URL' | 'DATA_DIR'>,
  opts: { memory?: boolean } = {},
): Promise<DbHandle> {
  if (env.DATABASE_URL && !opts.memory) {
    const [{ drizzle }, { default: pg }] = await Promise.all([
      import('drizzle-orm/node-postgres'),
      import('pg'),
    ]);
    const pool = new pg.Pool({ connectionString: env.DATABASE_URL });
    const db = drizzle(pool, { schema });
    return {
      db,
      migrate: () => runMigrations(db, 'node-postgres'),
      close: () => pool.end(),
    };
  }

  // PGlite is a devDependency; load lazily so production images need not ship it.
  let PGlite: typeof import('@electric-sql/pglite').PGlite;
  let drizzle: typeof import('drizzle-orm/pglite').drizzle;
  try {
    [{ PGlite }, { drizzle }] = await Promise.all([
      import('@electric-sql/pglite'),
      import('drizzle-orm/pglite'),
    ]);
  } catch {
    throw new Error('DATABASE_URL is not set and @electric-sql/pglite is not installed');
  }
  let dataDir: string | undefined;
  if (!opts.memory) {
    dataDir = path.resolve(env.DATA_DIR, 'pglite');
    mkdirSync(dataDir, { recursive: true });
  }
  const client = new PGlite(dataDir);
  const db = drizzle(client, { schema });
  return {
    db,
    migrate: () => runMigrations(db, 'pglite'),
    close: () => client.close(),
  };
}

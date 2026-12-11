import { loadEnv } from '../config/env.js';
import { createDb } from './client.js';

// `npm run db:migrate`: apply pending migrations to DATABASE_URL (or the local PGlite dir).
const env = loadEnv();
const handle = await createDb(env);
await handle.migrate();
await handle.close();
console.log('Migrations applied.');

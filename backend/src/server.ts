import { buildApp } from './app.js';
import { loadEnv } from './config/env.js';
import { createDb } from './db/client.js';
import { ConsoleEmailSender } from './email/sender.js';
import { JoseGoogleVerifier } from './modules/auth/google.js';

const env = loadEnv();
const handle = await createDb(env);
await handle.migrate();

// The Fastify logger is the single logger; the dev email sender writes through it.
const app = await buildApp({
  ctx: {
    db: handle.db,
    env,
    // Only the console sender exists so far; add a real provider behind EMAIL_PROVIDER.
    emailSender: {
      sendLoginCode: (to, code) => new ConsoleEmailSender(app.log).sendLoginCode(to, code),
    },
    googleVerifier: env.GOOGLE_CLIENT_IDS.length
      ? new JoseGoogleVerifier({ clientIds: env.GOOGLE_CLIENT_IDS })
      : undefined,
    now: () => new Date(),
  },
  logger: { level: env.LOG_LEVEL },
  corsOrigins: env.CORS_ORIGINS.split(',').map((s) => s.trim()),
  webAppUrl: env.WEB_APP_URL,
});

if (env.GOOGLE_CLIENT_IDS.length === 0) app.log.info('GOOGLE_CLIENT_IDS not set: POST /auth/google answers 503');
if (!env.DATABASE_URL) app.log.warn('DATABASE_URL not set: using embedded PGlite in %s', env.DATA_DIR);

const shutdown = async (signal: string) => {
  app.log.info({ signal }, 'shutting down');
  await app.close();
  await handle.close();
  process.exit(0);
};
process.on('SIGINT', () => void shutdown('SIGINT'));
process.on('SIGTERM', () => void shutdown('SIGTERM'));

await app.listen({ host: env.HOST, port: env.PORT });

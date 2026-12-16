import { z } from 'zod';

const schema = z.object({
  NODE_ENV: z.enum(['development', 'test', 'production']).default('development'),
  HOST: z.string().default('0.0.0.0'),
  PORT: z.coerce.number().int().min(0).max(65535).default(3000),
  LOG_LEVEL: z.enum(['fatal', 'error', 'warn', 'info', 'debug', 'trace', 'silent']).default('info'),
  /** Unset in dev/test: embedded PGlite is used instead. */
  DATABASE_URL: z.string().min(1).optional(),
  DATA_DIR: z.string().default('./.data'),
  AUTH_SECRET: z.string().min(8).default('dev-only-change-me'),
  EMAIL_PROVIDER: z.enum(['console']).default('console'),
  /** Comma-separated OAuth client ids accepted as the audience of Google ID tokens. Empty: Google sign-in is off. */
  GOOGLE_CLIENT_IDS: z
    .string()
    .default('')
    .transform((s) =>
      s
        .split(',')
        .map((id) => id.trim())
        .filter(Boolean),
    ),
  CORS_ORIGINS: z.string().default('*'),
  /** Web app base URL; target of the browser fallback link on /join/{code}. http(s) only. */
  WEB_APP_URL: z
    .url()
    .refine((u) => /^https?:\/\//i.test(u), 'must be an http(s) URL')
    .default('http://localhost:5173'),
});

export type Env = z.infer<typeof schema>;

/** Parses and validates process env. Throws a readable error on bad config. */
export function loadEnv(source: NodeJS.ProcessEnv = process.env): Env {
  const parsed = schema.safeParse(source);
  if (!parsed.success) {
    const issues = parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; ');
    throw new Error(`Invalid environment: ${issues}`);
  }
  const env = parsed.data;
  if (env.NODE_ENV === 'production') {
    if (!source.AUTH_SECRET) throw new Error('AUTH_SECRET is required in production');
    if (!env.DATABASE_URL) throw new Error('DATABASE_URL is required in production');
  }
  return env;
}

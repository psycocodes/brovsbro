import { createRemoteJWKSet, errors, jwtVerify, type JWTVerifyGetKey } from 'jose';

/** What we take from a verified Google ID token. */
export interface GoogleIdentity {
  /** Lowercased, trimmed. Google has already verified it (`email_verified === true`). */
  email: string;
  /** `given_name` if present, else `name`; untrusted free text, validated by the caller. */
  displayName: string | null;
}

/** Thrown for every way a token can be bad. The message never says which check failed. */
export class InvalidGoogleTokenError extends Error {
  constructor() {
    super('Invalid Google ID token');
    this.name = 'InvalidGoogleTokenError';
  }
}

/**
 * Verifies a Google ID token and returns who it belongs to. Injected through AppContext (like
 * EmailSender) so tests never touch the network. Implementations must throw
 * InvalidGoogleTokenError for any bad token and never log or echo the token.
 */
export interface GoogleVerifier {
  verifyIdToken(idToken: string): Promise<GoogleIdentity>;
}

export const GOOGLE_ISSUERS = ['accounts.google.com', 'https://accounts.google.com'];
export const GOOGLE_JWKS_URL = 'https://www.googleapis.com/oauth2/v3/certs';

/** jose error codes that mean "this token is bad" (as opposed to "we could not reach Google"). */
const BAD_TOKEN_CODES = new Set([
  'ERR_JOSE_ALG_NOT_ALLOWED',
  'ERR_JWKS_NO_MATCHING_KEY',
  'ERR_JWKS_MULTIPLE_MATCHING_KEYS',
  'ERR_JWS_INVALID',
  'ERR_JWS_SIGNATURE_VERIFICATION_FAILED',
  'ERR_JWT_CLAIM_VALIDATION_FAILED',
  'ERR_JWT_EXPIRED',
  'ERR_JWT_INVALID',
]);

export interface JoseGoogleVerifierOptions {
  /** OAuth client ids accepted as the token audience. Must be non-empty. */
  clientIds: readonly string[];
  /** Signing keys; defaults to Google's published JWKS (fetched lazily, cached by jose). */
  keys?: JWTVerifyGetKey;
  /** Clock for `exp`/`iat` checks. */
  now?: () => Date;
}

/**
 * Production verifier built on `jose`: RS256 signature against Google's JWKS, issuer, expiry,
 * audience in the configured client ids, and `email_verified === true`.
 */
export class JoseGoogleVerifier implements GoogleVerifier {
  private readonly keys: JWTVerifyGetKey;
  private readonly now: () => Date;
  private readonly clientIds: string[];

  constructor(opts: JoseGoogleVerifierOptions) {
    if (opts.clientIds.length === 0) throw new Error('JoseGoogleVerifier needs at least one client id');
    this.clientIds = [...opts.clientIds];
    this.keys = opts.keys ?? createRemoteJWKSet(new URL(GOOGLE_JWKS_URL));
    this.now = opts.now ?? (() => new Date());
  }

  async verifyIdToken(idToken: string): Promise<GoogleIdentity> {
    let payload;
    try {
      ({ payload } = await jwtVerify(idToken, this.keys, {
        algorithms: ['RS256'],
        issuer: GOOGLE_ISSUERS,
        audience: this.clientIds,
        requiredClaims: ['exp', 'sub'],
        currentDate: this.now(),
      }));
    } catch (err) {
      if (err instanceof errors.JOSEError && BAD_TOKEN_CODES.has(err.code)) throw new InvalidGoogleTokenError();
      // Could not fetch Google's keys, etc.: our problem, not a bad token. Surfaces as a 500.
      throw err;
    }

    if (payload.email_verified !== true) throw new InvalidGoogleTokenError();
    const email = typeof payload.email === 'string' ? payload.email.trim().toLowerCase() : '';
    if (!email) throw new InvalidGoogleTokenError();

    const pick = (v: unknown) => (typeof v === 'string' && v.trim() ? v.trim() : null);
    return { email, displayName: pick(payload.given_name) ?? pick(payload.name) };
  }
}

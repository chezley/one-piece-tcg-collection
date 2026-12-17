import type { Db } from './db';
import type { StoreSecret, StoreSecretName } from './secrets';

/**
 * Bindings and secrets of the stage Workers (web/wrangler.jsonc). The OAuth keys come from the
 * Cloudflare Secrets Store (STORE_* bindings, see secrets.ts) or from per-Worker secrets; see
 * web/README.md → Accounts.
 */
export type Env = EnvBase & { [K in StoreSecretName as `STORE_${K}`]?: StoreSecret };

interface EnvBase {
  ASSETS: { fetch(request: Request): Promise<Response> };
  /** D1, bound by .github/workflows/deploy.yml once the stage's database exists. */
  DB?: Db;
  /** Optional: the public origin used in OAuth redirect URIs (default: the request's origin). */
  AUTH_ORIGIN?: string;
  APPLE_TEAM_ID?: string;
  APPLE_KEY_ID?: string;
  /** The .p8 key's PEM text. */
  APPLE_PRIVATE_KEY?: string;
  /** Services ID used for web sign-in. */
  APPLE_SERVICES_ID?: string;
  /** Bundle ID of the iOS app (native Sign in with Apple). Default com.chezley.onepiecetcg. */
  APPLE_APP_ID?: string;
  /** SHA-256 fingerprint(s) of the Play app-signing certificate, for assetlinks.json (appLinks.ts). */
  ANDROID_CERT_SHA256?: string;
  GOOGLE_CLIENT_ID?: string;
  GOOGLE_CLIENT_SECRET?: string;
  DISCORD_CLIENT_ID?: string;
  DISCORD_CLIENT_SECRET?: string;
  /** PSA Public API access token for /api/cert/psa/<cert> (cert.ts). */
  PSA_API_TOKEN?: string;
}

import type { Db } from './db';

/**
 * Bindings and secrets of the stage Workers (web/wrangler.jsonc). Set the secrets with
 * `npx wrangler secret put NAME --env testing|staging` (no --env for production); see web/README.md.
 */
export interface Env {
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
  GOOGLE_CLIENT_ID?: string;
  GOOGLE_CLIENT_SECRET?: string;
  DISCORD_CLIENT_ID?: string;
  DISCORD_CLIENT_SECRET?: string;
}

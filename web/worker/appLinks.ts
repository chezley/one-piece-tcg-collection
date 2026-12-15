// The scanner hand-off (Collection → Scan on a computer shows a QR code for <origin>/scan, see
// src/pages/ScanPage.tsx). The phone opens that link in the LogPoseDeck app when it's installed:
//
//   iOS      Universal Links: the app's Associated Domains entitlement (applinks:logposedeck.com)
//            and /.well-known/apple-app-site-association, which needs APPLE_TEAM_ID.
//   Android  verified App Links: the autoVerify intent filter in AndroidManifest.xml and
//            /.well-known/assetlinks.json, which needs ANDROID_CERT_SHA256 (the Play app-signing
//            certificate's SHA-256 fingerprint, from Play Console → Test and release → App
//            integrity; several may be given, separated by commas).
//
// Without them these files are 404 and the link simply opens the browser scanner: /scan redirects
// to the website's own scan page (/#/scan; the site uses hash routes, app links only match paths).
// See web/README.md → Scanner app links.
//
// Friend invite links work the same way (ticket #214): <origin>/friend/<CODE>, also what a friend
// QR code holds, opens Add friend in the app, or redirects to My games on the website
// (/#/games?friend=<CODE>), which offers to add the code's owner.

export interface AppLinkEnv {
  APPLE_TEAM_ID?: string;
  /** Bundle ID of the iOS app. Default com.chezley.onepiecetcg. */
  APPLE_APP_ID?: string;
  ANDROID_CERT_SHA256?: string;
}

/** The Android app's application ID (android/app/build.gradle.kts). */
export const ANDROID_PACKAGE = 'com.logposedeck.android';
const DEFAULT_IOS_BUNDLE_ID = 'com.chezley.onepiecetcg';
/** Paths the apps open. */
export const APP_LINK_PATHS = ['/scan', '/friend/*'];

const json = (body: unknown) =>
  new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json', 'Cache-Control': 'public, max-age=3600' } });

/** apple-app-site-association, or null without a Team ID. */
export function appleAppSiteAssociation(env: AppLinkEnv): unknown | null {
  const team = env.APPLE_TEAM_ID?.trim();
  if (!team) return null;
  const appID = `${team}.${env.APPLE_APP_ID?.trim() || DEFAULT_IOS_BUNDLE_ID}`;
  return { applinks: { details: [{ appIDs: [appID], components: APP_LINK_PATHS.map((p) => ({ '/': p })) }] } };
}

/** assetlinks.json, or null without a fingerprint. Fingerprints are upper-case hex pairs. */
export function assetLinks(env: AppLinkEnv): unknown | null {
  const prints = (env.ANDROID_CERT_SHA256 ?? '')
    .split(',')
    .map((p) => p.trim().toUpperCase())
    .filter((p) => /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(p));
  if (prints.length === 0) return null;
  return [
    {
      relation: ['delegate_permission/common.handle_all_urls'],
      target: { namespace: 'android_app', package_name: ANDROID_PACKAGE, sha256_cert_fingerprints: prints },
    },
  ];
}

/** Handles /scan, /friend/<CODE> and the app-link files; null for any other path. */
export function handleAppLinks(request: Request, env: AppLinkEnv): Response | null {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, '') || '/';
  if (path === '/scan') return Response.redirect(`${url.origin}/#/scan`, 302);
  const friend = path.match(/^\/friend\/([A-Za-z0-9-]+)$/);
  if (friend) return Response.redirect(`${url.origin}/#/games?friend=${encodeURIComponent(friend[1])}`, 302);
  if (path === '/.well-known/apple-app-site-association' || path === '/apple-app-site-association') {
    const body = appleAppSiteAssociation(env);
    return body ? json(body) : new Response('Not found', { status: 404 });
  }
  if (path === '/.well-known/assetlinks.json') {
    const body = assetLinks(env);
    return body ? json(body) : new Response('Not found', { status: 404 });
  }
  return null;
}

/// <reference types="vite/client" />

/** The shared app version from the repo-root VERSION file. */
declare const __APP_VERSION__: string;

interface ImportMetaEnv {
  /** Optional same-origin card-art mirror: images load from `<base>/<CARD-ID>.png`. */
  readonly VITE_CARD_IMAGE_BASE?: string;
}

// Copies the card catalog, play-rate, price, tournament and spoiler data the native apps bundle into
// web/public/data, so the website always serves the exact same data as the
// iOS and Android apps. Runs automatically before `npm run dev` / `npm run build`.
import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const app = join(here, '..', '..', 'OnePieceTCG', 'OnePieceTCG');
const out = join(here, '..', 'public', 'data');
mkdirSync(out, { recursive: true });

const sets = [];
const cards = [];
for (const file of readdirSync(join(app, 'CatalogData')).filter((f) => f.endsWith('.json')).sort()) {
  const raw = JSON.parse(readFileSync(join(app, 'CatalogData', file), 'utf8'));
  sets.push({ code: raw.set.code, name: raw.set.name, cardCount: raw.cards.length });
  for (const c of raw.cards) {
    cards.push({
      id: c.id,
      name: c.name,
      set: raw.set.code,
      rarity: c.rarity,
      category: c.category ?? c.type,
      colors: c.colors ?? [],
      cost: c.cost ?? null,
      life: c.life ?? null,
      power: c.power ?? null,
      counter: c.counter ?? null,
      attribute: c.attribute ?? null,
      traits: c.traits ?? [],
      effect: c.effect ?? null,
      trigger: c.trigger ?? null,
      image: c.imageURL ?? null,
      variants: c.variants ?? [],
      variantRarities: c.variantRarities ?? {},
      reprintSets: c.reprintSets ?? {},
      products: c.products ?? [],
      block: c.blockIcon ?? null,
    });
  }
}

writeFileSync(join(out, 'catalog.json'), JSON.stringify({ sets, cards }));
writeFileSync(join(out, 'playrates.json'), readFileSync(join(app, 'PlayRates', 'playrates.json')));
writeFileSync(join(out, 'prices.json'), readFileSync(join(app, 'Prices', 'prices.json')));
// Buy links per art (tools/fetch_prices.py); optional, the apps fall back to a search.
if (existsSync(join(app, 'Prices', 'links.json'))) {
  writeFileSync(join(out, 'links.json'), readFileSync(join(app, 'Prices', 'links.json')));
}
// A year of daily prices (tools/fetch_prices.py) for the value charts; optional.
if (existsSync(join(app, 'Prices', 'price-history.json'))) {
  writeFileSync(join(out, 'price-history.json'), readFileSync(join(app, 'Prices', 'price-history.json')));
}
const tournaments = join(app, 'Tournaments', 'tournaments.json');
if (existsSync(tournaments)) writeFileSync(join(out, 'tournaments.json'), readFileSync(tournaments));
const spoilers = join(app, 'Spoilers', 'spoilers.json');
if (existsSync(spoilers)) writeFileSync(join(out, 'spoilers.json'), readFileSync(spoilers));
console.log(`synced ${cards.length} cards in ${sets.length} sets + play rates + prices + tournaments + spoilers -> public/data`);

// Text recognition for Collection → Scan (pages/ScanPage.tsx): self-host tesseract.js's worker,
// its WebAssembly cores and the English language data in public/ocr, so the scanner never
// loads code or data from a CDN. Only the scan page downloads them.
const modules = join(here, '..', 'node_modules');
const ocr = join(here, '..', 'public', 'ocr');
mkdirSync(ocr, { recursive: true });
const ocrFiles = [
  ['tesseract.js/dist/worker.min.js', 'worker.min.js'],
  ['tesseract.js-core/tesseract-core-lstm.wasm.js', 'tesseract-core-lstm.wasm.js'],
  ['tesseract.js-core/tesseract-core-simd-lstm.wasm.js', 'tesseract-core-simd-lstm.wasm.js'],
  ['@tesseract.js-data/eng/4.0.0_best_int/eng.traineddata.gz', 'eng.traineddata.gz'],
];
for (const [from, to] of ocrFiles) {
  if (existsSync(join(modules, from))) writeFileSync(join(ocr, to), readFileSync(join(modules, from)));
}
console.log('synced text recognition files -> public/ocr');

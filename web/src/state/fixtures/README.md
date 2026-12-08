Saved data exactly as the website stores it in localStorage today (format
version 1): `v1-collection.json` is `optcg.collection.v1`, `v1-decks.json` is
`optcg.decks.v1`. `migrate.test.ts` loads them with the current code and checks
nothing is lost. Never edit these when the format changes: add new fixtures for
the new version and keep these loading.

# Hafgana Radar
Android app that checks 100+ Israeli websites and channels every 5 minutes and shows when and where demonstrations take place:
type, reason, organiser, reported licence status, affected roads, distance from home or current location. English and Hebrew.

Plan and design decisions: [docs/PLAN.md](docs/PLAN.md).

- `engine/` – parsing, Hebrew extraction, merging, ranking. Test without the Android SDK: `HAFGANA_ENGINE_ONLY=1 gradle :engine:test :server:test`
- `scan/` – asking the sources, shared by app and server
- `server/` – optional server that checks every minute and pushes news to the phones: [server/README.md](server/README.md)
- `app/` – Android app. `gradle :app:assembleRelease` (needs `keystore.properties` for a signed build)
- `engine/src/main/resources/*.tsv` – sources and places; edit these to add a site, channel or junction.

For Google Play: target SDK 36 or higher, a higher `versionCode` with every upload, and the contact address under Settings › About must stay.

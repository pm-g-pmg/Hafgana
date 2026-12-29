# Hafgana Radar for iPhone

Native SwiftUI app (iOS 17+, no third-party code), English and Hebrew.
It is a thin client: the server finds the demonstrations, the phone shows them.

- **Data:** `https://hafgana-radar.onrender.com` by default, no access code
  (`AppSettings.defaultServerURL`). `GET /v1/events` for the list,
  `GET /v1/traffic` for the roads at live demonstrations (every two minutes
  while the app is on screen). Settings > Server takes another server, or an
  address ending in `.json` with the same list as a file, without traffic.
- **Alerts** are made on the phone when iOS refreshes the app in the
  background, so they can be late or missed; the app says so. The server cannot
  send push alerts yet. Once it has `/v1/push/register`, set
  `AppSettings.serverHasPush` to true and check the privacy texts again.
- **Privacy:** no account, no tracking. Places, settings and GPS position stay
  on the phone.

## Layout

- `project.yml`: XcodeGen spec. There is no checked-in `.xcodeproj`; make it
  with `brew install xcodegen && cd ios && DEVELOPMENT_TEAM=… xcodegen generate`.
  Every upload needs a higher `CURRENT_PROJECT_VERSION`.
- `HafganaRadar/App`: entry, background refresh, tabs
- `HafganaRadar/Models`: the server's data; status, confidence and sorting are
  ported from `engine/`
- `HafganaRadar/Services`: server, settings, alerts, location, offline copy
- `HafganaRadar/Views`: list, details, map, sources, settings, first start
- `HafganaRadar/Resources/places.json`: made from
  `engine/src/main/resources/places.tsv`; make it again when that file changes
- App icon: `docs/brand/logo.svg` at 1024 px, without the rounded corners,
  because iOS rounds them itself
- `../codemagic.yaml`: build and upload to TestFlight; says what to set up

## Not tested yet

Written and checked on Linux: never built with Xcode, never run on an iPhone.
Look at the layout in Hebrew, the map, background alerts and the first
Codemagic log.

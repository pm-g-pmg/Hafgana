# Server

One small server reads the sources around the clock and sends news to every phone at once. Direct sources (Telegram channels, police,
traffic, news feeds) are read about every minute, Google News searches every 5 minutes. Phones hold a connection open; they send no
place, no location and no identity (except the name of a place when someone answers "Is it still there?", see below). If the server is down, each phone checks the sources by itself, as before.

## Set up on Render (from a browser)
1. Sign in at render.com with GitHub and give it access to this repository.
2. **New › Blueprint**, choose the repository and the branch that contains `render.yaml`.
3. `ACCESS_KEY`: any long password. `X_TOKEN`: leave empty, or paste the X key (never put it in this repository). `TOMTOM_KEY`: see below, or empty.
4. When it is live, copy the `https://….onrender.com` address into the app: **Settings › Server**, with the same access code.

The app uses `https://hafgana-radar.onrender.com` unless the user enters another address (`DEFAULT_SERVER` in `Store.kt`). That server must have no `ACCESS_KEY`.

A free service sleeps after about 15 minutes in which no phone has asked it anything, and may be restarted at any time. It has no disk: after
a restart the list is rebuilt in a few minutes, but the counts of X posts and TomTom requests of today start again, so set a spending limit there as well.

## Set up on a machine of your own
Any Linux machine with 1 GB of memory, Docker, ports 80 and 443 open, and a name that points to it (a free one will do):

    ACCESS_KEY=… DOMAIN=radar.example.org docker compose -f server/compose.yml up -d --build

The https certificate is fetched and renewed by itself. The state is kept across restarts.

## Traffic at protests
**No readings in Israel (checked 31 December 2026).** TomTom lists Israel as covered, but its Traffic Flow knew no road at ten points on the Ayalon,
roads 1, 2, 4 and 6, in Haifa, Jerusalem and Beersheba (HTTP 400 "Point too far from nearest existing segment"), and its traffic tile of Tel Aviv was
empty; the same key and request gave a live reading in Amsterdam. `/traffic` therefore shows 0 places, with the reason for each, until another provider is used.
With a key from TomTom the server reads, about every 5 minutes, how fast the main road nearest to each live protest moves, and the app shows it.
Only places of protests are sent to TomTom, nothing about users. Readings are kept in memory and dropped after 20 minutes (a speed from before the protest: until it is over).
1. Make a free account at developer.tomtom.com, open the dashboard, and copy the key (or create one there with the Traffic API switched on).
2. Enter it as `TOMTOM_KEY` in the settings of the server. The key lives only there: never put it in this repository or in the app.
3. To see how well TomTom covers Israel, set `TRAFFIC_SURVEY` to `1` for one start and open `https://<server>/traffic?code=<access code>`. The same page lists every live protest with a link to Waze to compare by eye.

A reading made mostly from past weeks is reported as "not enough live data", never as moving traffic. Read TomTom's terms before giving the address to other people.

## Address search
The app's "Where are you driving?" looks up addresses and names of places through the server, with the same `TOMTOM_KEY`. In the TomTom dashboard the key needs three products:

| Product | Used for | Free a month (28 Dec 2026) | Limit a day | At most a month |
|---|---|---|---|---|
| Traffic Flow | roads at protests | 20,000 | `TOMTOM_DAILY_CAP` 600 | 18,600 |
| Geocoding API | every address, asked first | 20,000 | `GEOCODING_DAILY_CAP` 600 | 18,600 |
| Search API | names of places ("קניון עזריאלי") and unfinished words, only when Geocoding has nothing that fits | 2,500 | `SEARCH_DAILY_CAP` 80 | 2,480 |

When the Search limit is reached, addresses still work and places such as malls are missing until the next day (UTC). When both are used up the app says so and offers cities. `/traffic` shows today's requests of each and whether TomTom refuses the key for one of them. A product that was just switched on can take some minutes; after a refusal the server waits two minutes before it asks again.
What people type is not printed or written to disk. The last answers stay in memory for 15 minutes.

## "Is it still there?"
Since 2.5 people within about 1 km of a live protest can answer "Still there" or "It's over". The phone checks the distance and sends only the name of the place.
An answer counts once per phone, is shown as "Reported by users, not confirmed" and is forgotten after 45 minutes. It never ends a protest, starts one or causes an alert;
"Users say it's over" needs three phones and more of them than say the opposite. Everything is in memory and lost at a restart.

Every answer must carry a proof from Google Play that it comes from the app as installed from there on a certified phone (Play Integrity). **Until this is set up the question is hidden in the app.**
1. Play Console › the app › **Protected with Play › Play Integrity API › Get started › Link Cloud project**: make or choose a Google Cloud project. This also switches the API on.
2. console.cloud.google.com, the same project: the start page shows the **project number** (digits only). Enter it in the server's settings as `PLAY_PROJECT_NUMBER`.
3. The same project › **IAM & Admin › Service Accounts › Create service account** (any name, no role) › open it › **Keys › Add key › JSON**. A file is downloaded.
4. Paste the whole content of that file into the server's settings as `PLAY_INTEGRITY_KEY`, then delete the file. The key lives only there: never in this repository, the app or a chat.
5. Open `https://<server>/answers`. "Google Play check: ready" means it works; otherwise the page says what Google objects to. A failed trial is repeated every 5 minutes.

Google allows 10,000 checks a day; the server stops at 9,000. Apps installed from a file instead of Google Play are refused. `USER_ANSWERS=off` hides the question for everybody within minutes.

## Settings (environment variables)
| Name | Default | |
|---|---|---|
| `ACCESS_KEY` | empty | Phones must enter this code. Empty = everybody who knows the address can read the list |
| `X_TOKEN` | empty | Bearer token of the X API. Empty = X is not used and nothing is paid |
| `X_DAILY_CAP` | 300 | Most X posts paid for per day (Israel time). Half is kept until after 16:00 |
| `X_ACCOUNTS` | empty | X names, separated by commas, whose protest posts are all read; everybody else's only if they say where or when |
| `TOMTOM_KEY` | empty | Key of TomTom for Traffic, Geocoding and Search. Empty = no traffic and no address search |
| `TOMTOM_DAILY_CAP` | 600 | Most requests to TomTom per day (UTC): at most 18,600 a month, below the free allowance of about 20,000 for Traffic Flow. Raise it only if you accept paid use. The count is kept in memory and starts again when the server restarts |
| `GEOCODING_DAILY_CAP` | 600 | Most requests to TomTom's Geocoding API per day (UTC), see above. Starts again when the server restarts |
| `SEARCH_DAILY_CAP` | 80 | The same for the Search API |
| `TRAFFIC_SURVEY` | empty | `1` = look at every junction once at the start (about 140 requests) |
| `PLAY_PROJECT_NUMBER`, `PLAY_INTEGRITY_KEY` | empty | For answers to "Is it still there?", see above. Empty = the question is hidden |
| `USER_ANSWERS` | on | `off` = no answers |
| `SCAN_SECONDS` / `FULL_SECONDS` | 60 / 300 | Rhythm of the direct sources / with Google News |
| `DATA_DIR`, `PORT` | `/data`, 8080 | |

## Limits
At most 2,000 phones at once, and 500 from one internet address, because mobile networks put many customers behind the same one. A phone that is turned away checks the sources by itself.

## Interface
- `GET /v1/events?rev=R&wait=S` (header `X-Key`): the list as JSON as soon as it differs from version `R`, or 204 after `S` seconds (at most 300). `X-Age` = seconds since the last check.
- `GET /v1/traffic` (header `X-Key`): readings by place. `GET /traffic?code=…`: the same as a page for the owner.
- `POST /v1/geocode` (header `X-Key`, body: the typed text): suggestions with `label`, `lat`, `lon`, `precision`. A place such as a mall has the precision `HOUSE`. 429 = used up for today, 503 = not available.
- `GET /v1/answers` (header `X-Key`): whether answers are taken, and the counts by place. `GET /answers?code=…`: the state as text for the owner.
- `POST /v1/answer` (header `X-Key`, body `place`, `there`, `phone`, `token`): 200 with the new counts, 403 = not confirmed by Google Play, 409 = no live protest there, 429 = too many, 503 = not available.
- `GET /health`: 200 while checks succeed, 503 if none did for 15 minutes. Suitable for a free uptime monitor.

X's developer terms limit passing posts on to others. Read them before giving the address of a server with an X key to other people.

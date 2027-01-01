# Hafgana Radar – plan

Goal: tell a person in Israel **when and where a hafgana is happening or about to happen, who called it, why,
what kind it is, whether it is reported as licensed, and how close it is to them** – without them having to look.

## 1. Decisions that shape everything

| Question | Decision | Why |
|---|---|---|
| Server or phone? | The phone alone is enough. Since 2.3 the server at hafgana-radar.onrender.com by default (or the user's own) does the checking and pushes news; the phone falls back to checking by itself | A server is faster (about a minute) and saves battery and data, and one X key serves all phones. It never learns where a user is: filtering by place stays on the phone |
| Push without Google | The phone holds a request open until there is news | No Firebase account; works because the app has a foreground service anyway |
| How to run every 5 minutes? | Foreground service, type `specialUse`, woken by an alarm | `dataSync` services are stopped after 6 h/day on Android 15; WorkManager's minimum is 15 min |
| Doze | App asks for the battery-optimisation exemption | Without it Android stretches the 5 minutes when the phone is idle. The app shows real last-scan time |
| 100+ sites without 100+ heavy downloads | Direct feeds + Telegram previews + Google News queries of 4 sites each (larger ones silently lose their time limit); full sweep hourly, only new items in between | One grouped request checks many sites; saves data and avoids being blocked |
| X / Twitter | Free: with permission, read the notifications of the X app on the same phone. Optional: official API with the user's own paid key and a daily cap | X has no free read API; its embed feed forbids automated access in robots.txt, and Nitter is gone |
| Junction lists | Open the article when its headline promises places, on sites whose own feed we read; one event per place | The headline alone says "dozens of junctions" |
| Google refusals | All-outlets searches every scan, per-site searches take turns over 15 min, pause 14 min after HTTP 429/503 | Too many requests get refused |
| Classification | Rules + Hebrew dictionaries, on device, each label keeps the text that caused it | Works offline, free, explainable, testable |

## 2. "Sort by live-in"
Read as both things it can mean, both provided:
- **Near where I live** – pick a home city, or use GPS. Distance shown on every card.
- **Live now** – events in progress first.
Sorts: Smart (live, then soonest, then nearest) · Nearest · Soonest · Newest report · Most confirmed.

## 3. What is recorded per event
- **When**: start time/date in Asia/Jerusalem. "הערב", "מחר", "מוצ"ש", weekday and numeric dates are resolved against the *post's* date.
  A missing hour is shown as "time not stated", never guessed.
- **Status**: live / upcoming / ended / time unknown.
- **Where**: gazetteer of cities, junctions and squares with coordinates. A post listing six junctions makes six events.
- **Type**: demonstration, rally, march, vigil, road block, convoy, strike, prayer rally, clashes.
- **Reason**: draft & arrests, hostages, against government, right wing/against court, crime in Arab society, war, settlement/evictions,
  labour/cost of living, religion/Shabbat, police conduct, other.
- **By whom**: named organisers first; else the described public (e.g. "Haredi protesters"); else "not stated".
- **Legal**: licensed/coordinated · reported without licence · declared illegal by police · licence usually not needed (vigil) · not stated.
  Background shown in app: a licence is generally required for a procession, or an outdoor assembly with a political speech, of 50+ people;
  a quiet vigil generally is not covered. The app reports what sources say; it is not legal advice.
- **Roads** affected, **sources** with links, and a **confidence** level (independent outlets, type of outlet).

## 4. Avoiding wrong alerts
Reject: protests abroad, court/legislative "protest" with no gathering, anniversaries and past reports, cancelled events.
Merge: same place + same day + compatible reason and time = one event with several sources.
Notify once per event, only if live/upcoming, within the chosen radius, and above the chosen confidence.

## 5. Structure
- `engine/` pure Kotlin: parsers, extraction, merging, ranking. Unit tested on the JVM.
- `scan/` asking the sources and keeping the results; shared by app and server.
- `server/` the optional server, see [server/README.md](../server/README.md).
- `app/` Android: service, alarm, boot receiver, storage, location, notifications, Compose UI (English/Hebrew).
- `engine/src/main/resources/{feeds,sites,places}.tsv`: catalogues, editable without code changes.

## 6. Privacy
Location and chosen places never leave the phone, also with a server. Since 2.4 the text typed into the address search goes to the server and from there to TomTom; it is neither logged nor written to disk (`server/Geocoder.kt`), and the app keeps no history. Since 2.5 someone who answers "Is it still there?" tells the server the name of the place they are at, never the position (`app/AtProtest.kt`, `server/Crowd.kt`). What is read in notifications is not sent to the server either. No analytics. The X key is stored in app-private storage and excluded from backup.

## 7. Known limits
- Place coordinates are approximate (about 1–2 km for some junctions). There, a traffic reading may belong to another road.
- Traffic (TomTom, only with a server and a key) has not been compared with real protests yet. The way to a destination is checked along the straight line; Waze links carry no road to avoid.
- 0404, BeHadrei Haredim and Israel Hayom refuse automated reading; they are covered through Google News headlines only.
- Found are public posts, plus, if switched on, what the phone itself is notified of (X, Telegram groups and channels, WhatsApp groups). One-to-one chats are not read.
- About one alert in twenty is wrong and some protests are missed: 84% of the actionable posts in the held-out test set are recognised (EvalTest).
- Quiet channels and very large feeds are read every second or third check to save data; police and traffic channels every time.
- X does not document how it marks direct messages in notifications.
- A server in a data centre may be refused by sites that answer a phone, above all Google News.
- Sites change or block feeds. The Sources screen shows which worked on the last scan.
- Some phone makers kill background apps despite the exemption.

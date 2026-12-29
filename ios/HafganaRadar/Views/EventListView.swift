import SwiftUI

struct EventListView: View {
    @EnvironmentObject var model: AppModel
    @State private var search = ""
    @State private var showEnded = false
    @State private var path: [String] = []

    private var filtered: [ProtestEvent] {
        let now = Date()
        var list = model.visibleEvents(now: now)
        if !showEnded {
            list = list.filter { $0.status(now: now).rawValue < EventStatus.ended.rawValue }
        }
        let q = search.trimmingCharacters(in: .whitespaces).lowercased()
        if !q.isEmpty {
            list = list.filter { e in
                let hay = [
                    e.place?.en ?? "", e.place?.he ?? "",
                    e.types.map(\.en).joined(separator: " "), e.types.map(\.he).joined(separator: " "),
                    e.reason.en, e.reason.he,
                    e.organizers.joined(separator: " "), e.roads.joined(separator: " "),
                ].joined(separator: " ").lowercased()
                return hay.contains(q)
            }
        }
        return list
    }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                headerSection
                if let error = model.lastError {
                    Section {
                        Label(error, systemImage: "exclamationmark.triangle")
                            .font(.footnote)
                            .foregroundStyle(.orange)
                    }
                }
                if filtered.isEmpty {
                    Section {
                        ContentUnavailableView(
                            model.l("No demonstrations to show", "אין הפגנות להצגה"),
                            systemImage: "megaphone",
                            description: Text(model.l(
                                "When sources report a demonstration, it will appear here. Pull to refresh.",
                                "כשמקורות ידווחו על הפגנה, היא תופיע כאן. משכו לרענון."))
                        )
                    }
                } else {
                    Section {
                        ForEach(filtered) { event in
                            NavigationLink(value: event.id) {
                                EventRow(event: event)
                            }
                        }
                    }
                }
                Section {
                    Toggle(model.l("Show ended and cancelled", "הצג שהסתיימו ובוטלו"), isOn: $showEnded)
                        .font(.footnote)
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle(model.l("Hafgana Radar", "רדאר הפגנות"))
            .searchable(text: $search, prompt: model.l("Place, road, organiser…", "מקום, כביש, מארגן…"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Picker(model.l("Sort", "מיון"), selection: sortBinding) {
                            ForEach(EventSort.allCases, id: \.self) { s in
                                Text(model.hebrew ? s.he : s.en).tag(s)
                            }
                        }
                    } label: {
                        Label(model.l("Sort", "מיון"), systemImage: "arrow.up.arrow.down")
                    }
                }
            }
            .refreshable { await model.refresh() }
            .navigationDestination(for: String.self) { id in
                if let event = model.event(id: id) {
                    EventDetailView(event: event)
                } else {
                    ContentUnavailableView(
                        model.l("Event no longer listed", "האירוע כבר לא ברשימה"),
                        systemImage: "megaphone",
                        description: Text(model.l("It may have ended. Pull the list to refresh.",
                                                  "ייתכן שהסתיים. רעננו את הרשימה.")))
                }
            }
            .onChange(of: model.push.pendingEventId, initial: true) { _, id in
                if let id {
                    path = [id]
                    model.push.pendingEventId = nil
                }
            }
        }
    }

    private var sortBinding: Binding<EventSort> {
        Binding(get: { model.settings.sort },
                set: { v in model.updateSettings { $0.sort = v } })
    }

    private var headerSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    Image(systemName: "megaphone.fill")
                        .foregroundStyle(Brand.signal)
                    Text(model.l("Demonstrations in Israel", "הפגנות בישראל"))
                        .font(.headline)
                        .foregroundStyle(Brand.onHero)
                }
                Text(summaryText)
                    .font(.subheadline)
                    .foregroundStyle(Brand.onHeroSoft)
                if let scanned = model.snapshot.scannedDate {
                    Text(model.l("Sources last checked ", "מקורות נבדקו לאחרונה ")
                         + WhenText.relative(scanned, hebrew: model.hebrew))
                        .font(.caption)
                        .foregroundStyle(Brand.onHeroSoft)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 8)
            .listRowBackground(Brand.hero)
        }
    }

    private var summaryText: String {
        let now = Date()
        let live = model.events.filter { $0.status(now: now) == .live }.count
        let upcoming = model.events.filter { $0.status(now: now) == .upcoming }.count
        if live == 0 && upcoming == 0 {
            return model.l("Nothing live or upcoming in the current list.",
                           "אין כרגע אירועים מתקיימים או צפויים ברשימה.")
        }
        return model.l("\(live) live now · \(upcoming) upcoming",
                       "\(live) מתקיימות עכשיו · \(upcoming) צפויות")
    }
}

struct EventRow: View {
    @EnvironmentObject var model: AppModel
    let event: ProtestEvent

    var body: some View {
        let status = event.status()
        VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(title)
                    .font(.headline)
                    .lineLimit(2)
                Spacer(minLength: 4)
                StatusBadge(status: status, hebrew: model.hebrew)
            }
            Text(WhenText.text(for: event, hebrew: model.hebrew))
                .font(.subheadline)
                .foregroundStyle(.secondary)
            if let road = model.road(at: event), road.traffic.flow != .unsure {
                Label(model.hebrew ? road.traffic.flow.he : road.traffic.flow.en, systemImage: "car.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Brand.flowColor(road.traffic.flow))
            }
            HStack(spacing: 6) {
                if let km = event.distanceKm(from: model.here) {
                    Chip(text: WhenText.distance(km, hebrew: model.hebrew))
                }
                if !event.roads.isEmpty {
                    Chip(text: model.l("Roads: ", "כבישים: ") + event.roads.joined(separator: ", "))
                }
                Chip(text: model.hebrew ? event.confidence.he : event.confidence.en)
            }
        }
        .padding(.vertical, 4)
    }

    private var title: String {
        let type = event.types.first.map { model.hebrew ? $0.he : $0.en }
            ?? model.l("Demonstration", "הפגנה")
        if let place = event.place {
            return type + " · " + place.name(hebrew: model.hebrew)
        }
        if event.placeId == Places.nationwide {
            return type + " · " + model.l("Nationwide", "בכל הארץ")
        }
        return type + " · " + model.l("Place not stated", "מקום לא צוין")
    }
}

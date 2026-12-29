import SwiftUI
import MapKit

struct EventDetailView: View {
    @EnvironmentObject var model: AppModel
    let event: ProtestEvent

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        StatusBadge(status: event.status(), hebrew: model.hebrew)
                        Chip(text: model.hebrew ? event.confidence.he : event.confidence.en)
                    }
                    Text(title)
                        .font(.title3.weight(.semibold))
                    Label(WhenText.text(for: event, hebrew: model.hebrew), systemImage: "clock")
                        .foregroundStyle(.secondary)
                    if let km = event.distanceKm(from: model.here) {
                        Label(WhenText.distance(km, hebrew: model.hebrew), systemImage: "location")
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 4)
            }

            if let place = event.place {
                Section {
                    Map(initialPosition: .region(MKCoordinateRegion(
                        center: place.coordinate,
                        span: MKCoordinateSpan(latitudeDelta: 0.08, longitudeDelta: 0.08)))) {
                        Marker(place.name(hebrew: model.hebrew), coordinate: place.coordinate)
                            .tint(Brand.statusColor(event.status()))
                    }
                    .frame(height: 200)
                    .listRowInsets(EdgeInsets())
                }
            }

            if let road = model.road(at: event) {
                Section(model.l("Traffic now", "התנועה עכשיו")) {
                    Label(model.hebrew ? road.traffic.flow.he : road.traffic.flow.en, systemImage: "car.fill")
                        .font(.headline)
                        .foregroundStyle(Brand.flowColor(road.traffic.flow))
                    if let detail = road.traffic.detail(hebrew: model.hebrew) {
                        Text(detail).font(.subheadline)
                    }
                    Text(model.l("Main road near the approximate position, measured ",
                                 "הכביש הראשי ליד המיקום המשוער, נמדד ")
                         + WhenText.relative(road.at, hebrew: model.hebrew)
                         + model.l(". Slow traffic can have other causes. Data: TomTom.",
                                   ". לתנועה איטית יכולות להיות סיבות אחרות. נתונים: TomTom."))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            Section(model.l("Details", "פרטים")) {
                row(model.l("Type", "סוג"),
                    event.types.map { model.hebrew ? $0.he : $0.en }.joined(separator: ", "))
                row(model.l("Reason", "סיבה"), model.hebrew ? event.reason.he : event.reason.en)
                if !event.organizers.isEmpty {
                    row(model.l("Organiser", "מארגן"), event.organizers.joined(separator: ", "))
                }
                row(model.l("Licence", "אישור"), model.hebrew ? event.legal.he : event.legal.en)
                if let evidence = event.legalEvidence, !evidence.isEmpty {
                    row(model.l("Licence wording in source", "ניסוח האישור במקור"), evidence)
                }
                if !event.roads.isEmpty {
                    row(model.l("Affected roads", "כבישים מושפעים"), event.roads.joined(separator: ", "))
                }
                row(model.l("Confidence", "אמינות"),
                    (model.hebrew ? event.confidence.he : event.confidence.en)
                    + " · " + model.l("\(event.outlets) source(s)", "\(event.outlets) מקורות"))
            }

            Section(model.l("Sources", "מקורות")) {
                if event.sources.isEmpty {
                    Text(model.l("No sources listed.", "לא צוינו מקורות."))
                        .foregroundStyle(.secondary)
                }
                ForEach(event.sources.sorted { $0.published > $1.published }) { source in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(source.outlet).font(.subheadline.weight(.semibold))
                            Spacer()
                            Text(WhenText.relative(source.publishedDate, hebrew: model.hebrew))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        if !source.snippet.isEmpty {
                            Text(source.snippet)
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .lineLimit(4)
                        }
                        if let link = source.link {
                            Link(destination: link) {
                                Label(model.l("Open source", "פתח מקור"), systemImage: "arrow.up.forward.square")
                                    .font(.footnote)
                            }
                        }
                    }
                    .padding(.vertical, 2)
                }
            }

            Section {
                Text(model.l(
                    "The app reports what public sources say, for people of every opinion, and takes no side. Labels are detected automatically and can be wrong. Always check the linked source before changing your plans. This is not legal advice.",
                    "האפליקציה מביאה את מה שמקורות גלויים מפרסמים, לאנשים מכל הדעות, ואינה נוקטת עמדה. התיוג אוטומטי ועלול לטעות. תמיד בדקו את המקור המקושר לפני שינוי תוכניות. אין זה ייעוץ משפטי."))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        .navigationTitle(model.l("Demonstration", "הפגנה"))
        .navigationBarTitleDisplayMode(.inline)
    }

    private var title: String {
        let type = event.types.first.map { model.hebrew ? $0.he : $0.en }
            ?? model.l("Demonstration", "הפגנה")
        if let place = event.place { return type + " · " + place.name(hebrew: model.hebrew) }
        if event.placeId == Places.nationwide { return type + " · " + model.l("Nationwide", "בכל הארץ") }
        return type
    }

    private func row(_ label: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label).foregroundStyle(.secondary)
            Spacer(minLength: 12)
            Text(value).multilineTextAlignment(.trailing)
        }
        .font(.subheadline)
    }
}

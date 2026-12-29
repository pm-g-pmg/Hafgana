import SwiftUI

struct SourcesView: View {
    @EnvironmentObject var model: AppModel

    private var healthRows: [(name: String, health: Health)] {
        model.snapshot.health
            .map { (name: $0.key, health: $0.value) }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    private var outletCounts: [(outlet: String, count: Int)] {
        var counts: [String: Int] = [:]
        for e in model.events {
            for s in e.sources { counts[s.outlet, default: 0] += 1 }
        }
        return counts.map { (outlet: $0.key, count: $0.value) }
            .sorted { $0.count > $1.count }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text(model.l(
                        "100+ Israeli news sites, police and traffic channels are checked regularly and the reports turned into event cards. Every event links to its original sources.",
                        "יותר מ־100 אתרי חדשות, משטרה ותנועה בישראל נבדקים באופן קבוע והדיווחים הופכים לכרטיסי אירוע. כל אירוע מקושר למקורות המקוריים שלו."))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                    if let scanned = model.snapshot.scannedDate {
                        LabeledContent(model.l("Sources last checked", "מקורות נבדקו לאחרונה"),
                                       value: WhenText.relative(scanned, hebrew: model.hebrew))
                    }
                    if let fetched = model.lastFetchedAt {
                        LabeledContent(model.l("List last updated on this phone", "הרשימה עודכנה בטלפון"),
                                       value: WhenText.relative(fetched, hebrew: model.hebrew))
                    }
                    if let error = model.lastError {
                        Label(error, systemImage: "exclamationmark.triangle")
                            .font(.footnote)
                            .foregroundStyle(.orange)
                    }
                }

                if !healthRows.isEmpty {
                    Section(model.l("Source health", "מצב המקורות")) {
                        ForEach(healthRows, id: \.name) { row in
                            HStack(spacing: 10) {
                                Image(systemName: row.health.ok ? "checkmark.circle.fill" : "xmark.circle.fill")
                                    .foregroundStyle(row.health.ok ? .green : .red)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(row.name).font(.subheadline)
                                    if let error = row.health.error, !row.health.ok {
                                        Text(error).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                                    }
                                }
                                Spacer()
                                Text(model.l("\(row.health.items) items", "\(row.health.items) פריטים"))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }

                if !outletCounts.isEmpty {
                    Section(model.l("Outlets in the current list", "כלי תקשורת ברשימה הנוכחית")) {
                        ForEach(outletCounts, id: \.outlet) { row in
                            HStack {
                                Text(row.outlet).font(.subheadline)
                                Spacer()
                                Text("\(row.count)").foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            .navigationTitle(model.l("Sources", "מקורות"))
            .refreshable { await model.refresh() }
        }
    }
}

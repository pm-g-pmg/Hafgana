import SwiftUI

/// Searchable place picker over the gazetteer (cities first, then sites).
/// Single-select for home, multi-select for watched places.
struct PlacePickerView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) var dismiss
    let title: String
    let multiSelect: Bool
    @Binding var selected: [String]
    @State private var search = ""

    private var results: [Place] {
        let q = search.trimmingCharacters(in: .whitespaces).lowercased()
        let pool = Places.all.sorted {
            if ($0.kind == "city") != ($1.kind == "city") { return $0.kind == "city" }
            return $0.en < $1.en
        }
        guard !q.isEmpty else { return Array(pool.prefix(120)) }
        return pool.filter {
            $0.en.lowercased().contains(q) || $0.he.contains(search.trimmingCharacters(in: .whitespaces))
        }
    }

    var body: some View {
        List {
            if !multiSelect {
                Button {
                    selected = []
                    dismiss()
                } label: {
                    HStack {
                        Text(model.l("No home place", "ללא מקום בית"))
                        Spacer()
                        if selected.isEmpty { Image(systemName: "checkmark") }
                    }
                }
            }
            ForEach(results) { place in
                Button {
                    toggle(place.id)
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(place.name(hebrew: model.hebrew))
                                .foregroundStyle(.primary)
                            Text(model.hebrew ? place.en : place.he)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if selected.contains(place.id) {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(Brand.primary)
                        }
                    }
                }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $search, prompt: model.l("Search places", "חיפוש מקומות"))
        .toolbar {
            if multiSelect {
                ToolbarItem(placement: .confirmationAction) {
                    Button(model.l("Done", "סיום")) { dismiss() }
                }
            }
        }
    }

    private func toggle(_ id: String) {
        if multiSelect {
            if selected.contains(id) {
                selected.removeAll { $0 == id }
            } else if selected.count < 20 {
                selected.append(id)
            }
        } else {
            selected = [id]
            dismiss()
        }
    }
}

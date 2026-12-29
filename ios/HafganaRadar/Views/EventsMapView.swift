import SwiftUI
import MapKit

struct EventsMapView: View {
    @EnvironmentObject var model: AppModel
    @State private var selectedId: String?
    @State private var camera: MapCameraPosition = .region(MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 31.5, longitude: 34.9),
        span: MKCoordinateSpan(latitudeDelta: 3.4, longitudeDelta: 2.6)))

    private var mappable: [ProtestEvent] {
        let now = Date()
        return model.events.filter {
            $0.place != nil && $0.status(now: now).rawValue < EventStatus.ended.rawValue
        }
    }

    var body: some View {
        NavigationStack {
            Map(position: $camera, selection: $selectedId) {
                ForEach(mappable) { event in
                    if let place = event.place {
                        Marker(place.name(hebrew: model.hebrew),
                               systemImage: "megaphone.fill",
                               coordinate: place.coordinate)
                            .tint(Brand.statusColor(event.status()))
                            .tag(event.id)
                    }
                }
                if model.settings.useGPS {
                    UserAnnotation()
                }
            }
            .mapStyle(.standard)
            .navigationTitle(model.l("Map", "מפה"))
            .overlay(alignment: .bottom) {
                if mappable.isEmpty {
                    Text(model.l("No live or upcoming demonstrations with a known place.",
                                 "אין הפגנות מתקיימות או צפויות עם מקום ידוע."))
                        .font(.footnote)
                        .padding(10)
                        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 10))
                        .padding()
                }
            }
            .sheet(item: selectedEvent) { event in
                NavigationStack {
                    EventDetailView(event: event)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button(model.l("Done", "סיום")) { selectedId = nil }
                            }
                        }
                }
                .presentationDetents([.medium, .large])
            }
        }
    }

    private var selectedEvent: Binding<ProtestEvent?> {
        Binding(
            get: { selectedId.flatMap { model.event(id: $0) } },
            set: { selectedId = $0?.id }
        )
    }
}

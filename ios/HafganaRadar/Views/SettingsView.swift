import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var model: AppModel
    @State private var homeSelection: [String] = []
    @State private var watchedSelection: [String] = []
    @State private var serverURLDraft = ""
    @State private var serverKeyDraft = ""
    @State private var testingServer = false

    var body: some View {
        NavigationStack {
            Form {
                languageSection
                placesSection
                alertsSection
                locationSection
                serverSection
                aboutSection
            }
            .navigationTitle(model.l("Settings", "הגדרות"))
            .onAppear {
                homeSelection = model.settings.homePlaceId.map { [$0] } ?? []
                watchedSelection = model.settings.watchedPlaceIds
                serverURLDraft = model.settings.serverURL
                serverKeyDraft = model.settings.serverKey
                Task { await model.push.refreshAuthorization() }
            }
            .onChange(of: homeSelection) { _, v in
                model.updateSettings { $0.homePlaceId = v.first }
            }
            .onChange(of: watchedSelection) { _, v in
                model.updateSettings { $0.watchedPlaceIds = v }
            }
        }
    }

    // MARK: Sections

    private var languageSection: some View {
        Section(model.l("Language", "שפה")) {
            Picker(model.l("Language", "שפה"), selection: languageBinding) {
                Text("English").tag("en")
                Text("עברית").tag("he")
            }
            .pickerStyle(.segmented)
        }
    }

    private var placesSection: some View {
        Section {
            NavigationLink {
                PlacePickerView(title: model.l("Home place", "מקום בית"),
                                multiSelect: false, selected: $homeSelection)
            } label: {
                LabeledContent(model.l("Home place", "מקום בית"),
                               value: Places.byId(model.settings.homePlaceId)?.name(hebrew: model.hebrew)
                                   ?? model.l("Not chosen", "לא נבחר"))
            }
            NavigationLink {
                PlacePickerView(title: model.l("Watched places", "מקומות במעקב"),
                                multiSelect: true, selected: $watchedSelection)
            } label: {
                LabeledContent(model.l("Watched places", "מקומות במעקב"),
                               value: watchedSummary)
            }
            Picker(model.l("Alert radius", "רדיוס התראות"), selection: radiusBinding) {
                Text(model.l("That place only", "המקום בלבד")).tag(0)
                Text("5 km").tag(5)
                Text("10 km").tag(10)
                Text("25 km").tag(25)
                Text("50 km").tag(50)
                Text("100 km").tag(100)
            }
        } header: {
            Text(model.l("Places", "מקומות"))
        } footer: {
            Text(model.l(
                model.settings.alertsAreLocal
                    ? "Distances are measured from your home place (or GPS, if on). Your places and location stay on this phone."
                    : "Distances are measured from your home place (or GPS, if on). Alert places are the only thing sent to the server, and only while alerts are on — never your GPS location.",
                model.settings.alertsAreLocal
                    ? "המרחקים נמדדים ממקום הבית (או מ־GPS, אם מופעל). המקומות והמיקום שלכם נשארים בטלפון הזה."
                    : "המרחקים נמדדים ממקום הבית (או מ־GPS, אם מופעל). מקומות ההתראות הם הדבר היחיד שנשלח לשרת, ורק כשההתראות מופעלות — לעולם לא מיקום ה־GPS שלך."))
        }
    }

    private var alertsSection: some View {
        Section {
            Toggle(model.l("Alert me about demonstrations", "התרע על הפגנות"),
                   isOn: alertsBinding)
            if model.settings.alertsEnabled {
                Picker(model.l("Only when confidence is at least", "רק כשאמינות לפחות"),
                       selection: confidenceBinding) {
                    ForEach(Confidence.allCases, id: \.self) { c in
                        Text(model.hebrew ? c.he : c.en).tag(c)
                    }
                }
                Toggle(model.l("Quiet hours", "שעות שקט"), isOn: quietBinding)
                if model.settings.quietEnabled {
                    DatePicker(model.l("From", "מ־"), selection: quietFromBinding,
                               displayedComponents: .hourAndMinute)
                    DatePicker(model.l("Until", "עד"), selection: quietToBinding,
                               displayedComponents: .hourAndMinute)
                }
                Toggle(model.l("Quiet on Shabbat", "שקט בשבת"), isOn: shabbatBinding)
            }
            if model.push.authorization == .denied {
                Text(model.l(
                    "Notifications are turned off for this app in iPhone Settings. Alerts cannot arrive until they are allowed there.",
                    "ההתראות כבויות לאפליקציה זו בהגדרות האייפון. התראות לא יגיעו עד שיורשו שם."))
                    .font(.footnote)
                    .foregroundStyle(.orange)
            }
        } header: {
            Text(model.l("Alerts", "התראות"))
        } footer: {
            Text(alertsFooter)
        }
    }

    private var locationSection: some View {
        Section {
            Toggle(model.l("Use my location for distances", "השתמש במיקום שלי למרחקים"),
                   isOn: gpsBinding)
        } header: {
            Text(model.l("Location", "מיקום"))
        } footer: {
            Text(model.l(
                "Optional. Your location is used only on this phone to show distances; it is never sent anywhere.",
                "אופציונלי. המיקום משמש רק בטלפון הזה להצגת מרחקים; הוא לא נשלח לשום מקום."))
        }
    }

    private var serverSection: some View {
        Section {
            TextField(model.l("Server address (https)", "כתובת השרת (https)"),
                      text: $serverURLDraft)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .keyboardType(.URL)
            SecureField(model.l("Access code (if the server needs one)", "קוד גישה (אם השרת דורש)"),
                        text: $serverKeyDraft)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            Button {
                applyServer()
            } label: {
                if testingServer {
                    HStack { ProgressView(); Text(model.l("Checking…", "בודק…")) }
                } else {
                    Text(model.l("Save and check connection", "שמור ובדוק חיבור"))
                }
            }
            .disabled(testingServer)
            if let error = model.lastError {
                Text(error).font(.footnote).foregroundStyle(.orange)
            } else if model.lastFetchedAt != nil {
                Label(model.l("Connected. The list is up to date.", "מחובר. הרשימה מעודכנת."),
                      systemImage: "checkmark.circle")
                    .font(.footnote)
                    .foregroundStyle(.green)
            }
        } header: {
            Text(model.l("Server", "שרת"))
        } footer: {
            Text(model.l(
                "By default the app reads the public Hafgana Radar server, which needs no access code. You can enter another Hafgana server instead; leave the address empty to go back.",
                "כברירת מחדל האפליקציה קוראת מהשרת הציבורי של רדאר הפגנות, שאינו דורש קוד גישה. אפשר להזין שרת Hafgana אחר; השאירו את הכתובת ריקה כדי לחזור."))
        }
    }

    private var aboutSection: some View {
        Section(model.l("About", "אודות")) {
            LabeledContent(model.l("Hafgana Radar", "רדאר הפגנות"),
                           value: model.l("Version ", "גרסה ") + appVersion)
            Text(model.l(
                "The app reports what public sources say, for people of every opinion, and takes no side. Labels are detected automatically and can be wrong. It has no account and no tracking; your places and location stay on this phone.",
                "האפליקציה מביאה את מה שמקורות גלויים מפרסמים, לאנשים מכל הדעות, ואינה נוקטת עמדה. התיוג אוטומטי ועלול לטעות. אין חשבון ואין מעקב; המקומות והמיקום נשארים בטלפון הזה."))
                .font(.footnote)
                .foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 4) {
                Text(model.l("Contact us", "צור קשר")).font(.subheadline.weight(.semibold))
                Text(model.l("Questions, corrections or feedback about Hafgana Radar:",
                             "שאלות, תיקונים או משוב על רדאר הפגנות:"))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                if let mail = URL(string: "mailto:peretz5gutmann@gmail.com?subject=Hafgana%20Radar") {
                    Link("peretz5gutmann@gmail.com", destination: mail)
                }
            }
            if let privacy = URL(string: "https://github.com/pm-g-pmg/Hafgana/blob/claude/jolly-rubin-7hov8i/PRIVACY.md") {
                Link(model.l("Privacy policy", "מדיניות פרטיות"), destination: privacy)
            }
        }
    }

    // MARK: Bindings

    private var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "2.4"
    }

    private var watchedSummary: String {
        let names = model.settings.watchedPlaceIds.compactMap { Places.byId($0)?.name(hebrew: model.hebrew) }
        if names.isEmpty { return model.l("None", "אין") }
        return names.joined(separator: ", ")
    }

    private var alertsFooter: String {
        if model.settings.alertsAreLocal {
            return model.l(
                "Alerts are checked on this phone when iOS refreshes the app in the background, so an alert can arrive late or be missed. Instant push alerts are coming later. Quiet hours and Shabbat hold alerts back.",
                "ההתראות נבדקות בטלפון הזה כש־iOS מרענן את האפליקציה ברקע, אז התראה יכולה להגיע באיחור או להתפספס. התראות מיידיות יגיעו בהמשך. שעות שקט ושבת מעכבות התראות.")
        }
        if model.settings.alertPlaceIds == [Places.nationwide] {
            return model.l(
                "No places chosen, so alerts cover the whole country. Choose a home or watched place above to narrow them. Alerts are best-effort; a push can be delayed by the phone.",
                "לא נבחרו מקומות, אז ההתראות מכסות את כל הארץ. בחרו מקום בית או מקומות במעקב למעלה כדי לצמצם. ההתראות הן במאמץ סביר; התראה יכולה להתעכב בטלפון.")
        }
        return model.l(
            "One alert per demonstration near your chosen places. Quiet hours and Shabbat hold alerts back. Alerts are best-effort; a push can be delayed by the phone.",
            "התראה אחת לכל הפגנה ליד המקומות שבחרתם. שעות שקט ושבת מעכבות התראות. ההתראות הן במאמץ סביר; התראה יכולה להתעכב בטלפון.")
    }

    private var languageBinding: Binding<String> {
        Binding(get: { model.settings.language },
                set: { v in model.updateSettings { $0.language = v } })
    }
    private var radiusBinding: Binding<Int> {
        Binding(get: { model.settings.radiusKm },
                set: { v in model.updateSettings { $0.radiusKm = v } })
    }
    private var confidenceBinding: Binding<Confidence> {
        Binding(get: { model.settings.minConfidence },
                set: { v in model.updateSettings { $0.minConfidence = v } })
    }
    private var quietBinding: Binding<Bool> {
        Binding(get: { model.settings.quietEnabled },
                set: { v in model.updateSettings { $0.quietEnabled = v } })
    }
    private var shabbatBinding: Binding<Bool> {
        Binding(get: { model.settings.shabbatQuiet },
                set: { v in model.updateSettings { $0.shabbatQuiet = v } })
    }
    private var gpsBinding: Binding<Bool> {
        Binding(get: { model.settings.useGPS },
                set: { v in model.updateSettings { $0.useGPS = v } })
    }
    private var alertsBinding: Binding<Bool> {
        Binding(get: { model.settings.alertsEnabled },
                set: { v in Task { await model.setAlerts(enabled: v) } })
    }
    private var quietFromBinding: Binding<Date> {
        Binding(get: { Self.date(fromHHmm: model.settings.quietFrom) },
                set: { d in model.updateSettings { $0.quietFrom = Self.hhmm(from: d) } })
    }
    private var quietToBinding: Binding<Date> {
        Binding(get: { Self.date(fromHHmm: model.settings.quietTo) },
                set: { d in model.updateSettings { $0.quietTo = Self.hhmm(from: d) } })
    }

    private static func date(fromHHmm s: String) -> Date {
        let parts = s.split(separator: ":").compactMap { Int($0) }
        var comps = DateComponents()
        comps.hour = parts.count > 0 ? parts[0] : 23
        comps.minute = parts.count > 1 ? parts[1] : 0
        return Calendar.current.date(from: comps) ?? Date()
    }

    private static func hhmm(from date: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        f.locale = Locale(identifier: "en_US_POSIX")
        return f.string(from: date)
    }

    private func applyServer() {
        testingServer = true
        serverURLDraft = serverURLDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        if serverURLDraft.isEmpty {
            serverURLDraft = AppSettings.defaultServerURL
            serverKeyDraft = ""
        }
        model.updateSettings {
            $0.serverURL = serverURLDraft
            $0.serverKey = serverKeyDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        Task {
            await model.refresh()
            await model.refreshTraffic()
            if model.settings.alertsEnabled {
                try? await model.push.syncSubscription(settings: model.settings)
            }
            testingServer = false
        }
    }
}

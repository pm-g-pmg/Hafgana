import SwiftUI

/// First-run: what the app does, language, home place, alert opt-in with
/// the privacy disclosure in plain words.
struct OnboardingView: View {
    @EnvironmentObject var model: AppModel
    @State private var homeSelection: [String] = []
    @State private var wantsAlerts = true

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    header
                    Text(model.l(
                        "Hafgana Radar tells you when and where a demonstration is happening or about to happen in Israel — who called it, why, whether it is reported as licensed, which roads are affected, and how close it is to you.",
                        "רדאר הפגנות מספר לכם מתי ואיפה מתקיימת הפגנה בישראל או עומדת להתקיים — מי קרא לה, למה, האם דווח שיש לה אישור, אילו כבישים מושפעים, וכמה היא קרובה אליכם."))
                    Text(model.l(
                        "The list is updated regularly from 100+ Israeli news sites, police and traffic channels. The app reports what sources say, for people of every opinion, and takes no side. Some reports will be wrong or missed — always check the linked source.",
                        "הרשימה מתעדכנת באופן קבוע מיותר מ־100 אתרי חדשות, משטרה ותנועה בישראל. האפליקציה מביאה את מה שמקורות אומרים, לאנשים מכל הדעות, ואינה נוקטת עמדה. חלק מהדיווחים יהיו שגויים או יוחמצו — תמיד בדקו את המקור המקושר."))
                        .foregroundStyle(.secondary)

                    VStack(alignment: .leading, spacing: 10) {
                        Text(model.l("Language", "שפה")).font(.headline)
                        Picker(model.l("Language", "שפה"), selection: languageBinding) {
                            Text("English").tag("en")
                            Text("עברית").tag("he")
                        }
                        .pickerStyle(.segmented)
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text(model.l("Your home place", "מקום הבית שלך")).font(.headline)
                        NavigationLink {
                            PlacePickerView(title: model.l("Home place", "מקום בית"),
                                            multiSelect: false, selected: $homeSelection)
                        } label: {
                            HStack {
                                Text(Places.byId(homeSelection.first)?.name(hebrew: model.hebrew)
                                     ?? model.l("Choose a place…", "בחרו מקום…"))
                                Spacer()
                                Image(systemName: "chevron.forward")
                                    .foregroundStyle(.secondary)
                            }
                            .padding()
                            .background(Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 12))
                        }
                        Text(model.l(
                            "Used for distances and, if you want alerts, for choosing which demonstrations alert you. You can change it any time in Settings.",
                            "משמש למרחקים, ואם תרצו התראות, לבחירת ההפגנות שיתריעו לכם. אפשר לשנות בכל עת בהגדרות."))
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Toggle(model.l("Alert me about nearby demonstrations", "התרע על הפגנות בקרבתי"),
                               isOn: $wantsAlerts)
                            .font(.headline)
                        Text(model.l(
                            "Alerts are checked on this phone when iOS refreshes the app in the background, so an alert can arrive late or be missed — instant push alerts are coming later. Nothing about you is sent anywhere: no GPS location, no name, no account.",
                            "ההתראות נבדקות בטלפון הזה כש־iOS מרענן את האפליקציה ברקע, אז התראה יכולה להגיע באיחור או להתפספס — התראות מיידיות יגיעו בהמשך. שום דבר עליכם לא נשלח לשום מקום: לא מיקום GPS, לא שם, לא חשבון."))
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }

                    Button {
                        finish()
                    } label: {
                        Text(model.l("Start", "התחל"))
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(Brand.primary)
                }
                .padding()
            }
            .navigationBarHidden(true)
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 10) {
            Image(systemName: "megaphone.fill")
                .font(.largeTitle)
                .foregroundStyle(Brand.signal)
            Text(model.l("Hafgana Radar", "רדאר הפגנות"))
                .font(.largeTitle.weight(.bold))
                .foregroundStyle(Brand.onHero)
            Text(model.l("Know when and where demonstrations happen in Israel — before you get stuck.",
                         "דעו מתי ואיפה מתקיימות הפגנות בישראל — לפני שתיתקעו."))
                .foregroundStyle(Brand.onHeroSoft)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
        .background(Brand.hero, in: RoundedRectangle(cornerRadius: 20))
    }

    private var languageBinding: Binding<String> {
        Binding(get: { model.settings.language },
                set: { v in model.updateSettings { $0.language = v } })
    }

    private func finish() {
        model.updateSettings {
            $0.homePlaceId = homeSelection.first
            $0.onboarded = true
        }
        if wantsAlerts {
            Task { await model.setAlerts(enabled: true) }
        }
    }
}

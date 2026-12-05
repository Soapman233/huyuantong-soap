import SwiftUI

@main
struct CampusApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var scenePhase
    @State private var selected = "demo"
    var body: some Scene {
        WindowGroup {
            TabView(selection: $selected) {
                CampusWebView().tabItem { Label("离线示例", systemImage: "calendar") }.tag("demo")
                AcademicView().tabItem { Label("教务课表", systemImage: "person.crop.circle") }.tag("course")
                LifeView().tabItem { Label("生活余额", systemImage: "creditcard") }.tag("life")
                CardSettingsView().tabItem { Label("卡片与提醒", systemImage: "square.grid.2x2") }.tag("settings")
            }
            .task {
                openPendingCourse()
                _ = CardPublisher.refresh()
                _ = await CourseReminders.shared.rebuild()
            }
            .onReceive(NotificationCenter.default.publisher(for: Notification.Name("CampusOpenCourse"))) { _ in openPendingCourse() }
            .onOpenURL { url in
                guard url.scheme == "huyuantong" else { return }
                if url.host == "course" { selected = "course" }
                if ["wallet", "utilities"].contains(url.host ?? "") { selected = "life" }
            }
            .onChange(of: scenePhase) { _, phase in
                if phase == .active { _ = CardPublisher.refresh(); Task { _ = await CourseReminders.shared.rebuild() } }
            }
        }
    }
    private func openPendingCourse() {
        if UserDefaults.standard.bool(forKey: "navigation.pendingCourse") {
            selected = "course"
            UserDefaults.standard.removeObject(forKey: "navigation.pendingCourse")
        }
    }
}

import SwiftUI

@main
struct CampusApp: App {
    var body: some Scene {
        WindowGroup {
            TabView {
                CampusWebView().tabItem { Label("离线示例", systemImage: "calendar") }
                AcademicView().tabItem { Label("教务课表", systemImage: "person.crop.circle") }
            }
        }
    }
}

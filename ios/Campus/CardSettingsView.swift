import SwiftUI
import WidgetKit

@MainActor
enum CardPublisher {
    static func refresh() -> String? {
        if !UserDefaults.standard.bool(forKey: "cards.enabled") && !UserDefaults.standard.bool(forKey: "cards.wasShared") { return nil }
        do {
            let store = try WidgetSnapshotStore.shared()
            guard UserDefaults.standard.bool(forKey: "cards.enabled") else {
                try store.write(.empty); UserDefaults.standard.set(false, forKey: "cards.wasShared")
                WidgetCenter.shared.reloadAllTimelines(); return nil
            }
            var cards = try store.read()
            let campus = try CampusVault().read()
            cards.slots = campus?.timetable?.slots ?? []
            cards.calendar = campus?.calendar
            cards.coursesUpdatedAt = campus?.timetable?.fetchedAt
            cards.courseNeedsLogin = campus?.authRequired == true
            cards.hideAmounts = !UserDefaults.standard.bool(forKey: "cards.showAmounts")
            let life = try LifeVault().read()
            cards.wallet = life.wallet
            cards.utilities = life.utilities
            try store.write(cards)
            UserDefaults.standard.set(true, forKey: "cards.wasShared")
            WidgetCenter.shared.reloadAllTimelines()
            return nil
        } catch { return "桌面卡片更新失败，请检查 App Group 配置并重新打开应用。" }
    }
}

struct CardSettingsView: View {
    @AppStorage("cards.enabled") private var cardsEnabled = false
    @AppStorage("cards.showAmounts") private var showAmounts = false
    @AppStorage("reminders.enabled") private var remindersEnabled = false
    @AppStorage("reminders.minutes") private var minutes = 10
    @State private var message: String?
    @State private var reminderStatus = ""
    @State private var requesting = false
    var body: some View {
        NavigationStack {
            Form {
                Section("桌面卡片") {
                    Toggle("向桌面卡片共享摘要", isOn: $cardsEnabled)
                    Toggle("显示余额数值", isOn: $showAmounts).disabled(!cardsEnabled)
                    Text("长按桌面 → 添加小组件 → 湖院通。可分别添加下节课、钱包、水电卡片，自由排列大小。卡片使用最近同步的缓存，系统决定刷新时机。")
                        .font(.footnote)
                    Button("重新更新卡片") { message = CardPublisher.refresh() ?? "已请求刷新桌面卡片" }
                    if let message { Text(message).font(.caption) }
                }
                Section("课程提醒") {
                    Toggle("开启课程提醒", isOn: Binding(get: { remindersEnabled }, set: { enabled in
                        requesting = true
                        Task {
                            if enabled {
                                do { remindersEnabled = try await CourseReminders.shared.requestPermission() }
                                catch { remindersEnabled = false }
                            } else { remindersEnabled = false; await CourseReminders.shared.cancel() }
                            reminderStatus = await CourseReminders.shared.rebuild()
                            requesting = false
                        }
                    })).disabled(requesting)
                    Picker("提前提醒", selection: $minutes) {
                        ForEach([5, 10, 15, 30], id: \.self) { Text("\($0) 分钟").tag($0) }
                    }.disabled(requesting)
                    Button("重新安排提醒") { Task { reminderStatus = await CourseReminders.shared.rebuild() } }.disabled(requesting)
                    Text(reminderStatus).font(.caption)
                    Text("仅为已确认学期且周次可解析的课程安排提醒。离线仍可触发；系统通知设置、专注模式和设备状态可能影响展示。每次打开应用会补充未来 28 天，长期不打开时不会无限续排。")
                        .font(.footnote)
                }
            }.navigationTitle("卡片与提醒")
                .onChange(of: cardsEnabled) { _, _ in message = CardPublisher.refresh() }
                .onChange(of: showAmounts) { _, _ in message = CardPublisher.refresh() }
                .onChange(of: minutes) { _, _ in Task { reminderStatus = await CourseReminders.shared.rebuild() } }
        }
    }
}

import Foundation
import UserNotifications

@MainActor
final class CourseReminders {
    static let shared = CourseReminders()
    private let center = UNUserNotificationCenter.current()
    private let prefix = "campus.course."
    private var revision = 0
    func requestPermission() async throws -> Bool {
        try await center.requestAuthorization(options: [.alert, .sound])
    }
    func cancel() async {
        revision += 1
        let token = revision
        let ids = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(prefix) }
        guard token == revision else { return }
        center.removePendingNotificationRequests(withIdentifiers: ids)
        let delivered = await center.deliveredNotifications().map { $0.request.identifier }.filter { $0.hasPrefix(prefix) }
        guard token == revision else { return }
        center.removeDeliveredNotifications(withIdentifiers: delivered)
    }
    func rebuild() async -> String {
        revision += 1
        let token = revision
        let pending = await center.pendingNotificationRequests()
        guard token == revision else { return "提醒计划已更新" }
        center.removePendingNotificationRequests(withIdentifiers: pending.map(\.identifier).filter { $0.hasPrefix(prefix) })
        guard UserDefaults.standard.bool(forKey: "reminders.enabled") else { return "课程提醒已关闭" }
        let settings = await center.notificationSettings()
        guard token == revision else { return "提醒计划已更新" }
        guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return "通知权限未开启，请在系统设置中允许通知" }
        do {
            guard let snapshot = try CampusVault().read(), snapshot.authRequired != true,
                  let term = snapshot.calendar, let table = snapshot.timetable else { return "请登录、同步课表并确认学期日期" }
            let minutes = UserDefaults.standard.object(forKey: "reminders.minutes") as? Int ?? 10
            let otherCount = pending.filter { !$0.identifier.hasPrefix(prefix) }.count
            let events = CourseClock.reminders(slots: table.slots, term: term, now: Date(), minutes: minutes, limit: max(0, 60 - otherCount))
            for event in events {
                guard token == revision else { return "提醒计划已更新" }
                let content = UNMutableNotificationContent()
                content.title = "即将上课：\(event.name)"
                content.body = event.room.isEmpty ? "请查看课表安排" : "教室：\(event.room)"
                content.sound = .default
                content.userInfo = ["route": "course"]
                var parts = TermCalendar.calendar.dateComponents([.year, .month, .day, .hour, .minute], from: event.start.addingTimeInterval(-Double(minutes * 60)))
                parts.timeZone = TermCalendar.calendar.timeZone
                let request = UNNotificationRequest(identifier: prefix + String(token) + "." + event.id, content: content,
                                                     trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false))
                try await center.add(request)
                if token != revision {
                    // An obsolete in-flight add must not resurrect a cancelled notification.
                    center.removePendingNotificationRequests(withIdentifiers: [request.identifier])
                    return "提醒计划已更新"
                }
            }
            return "已安排 \(events.count) 条提醒（未来 28 天，最多 60 条）；打开应用时自动补充"
        } catch {
            let current = await center.pendingNotificationRequests()
            if token == revision { center.removePendingNotificationRequests(withIdentifiers: current.map(\.identifier).filter { $0.hasPrefix(prefix) }) }
            return "提醒安排失败，请解锁设备并重新打开应用"
        }
    }
}

import SwiftUI
import WidgetKit

struct CampusEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot
    let unavailable: Bool
}

struct CampusProvider: TimelineProvider {
    func placeholder(in context: Context) -> CampusEntry { CampusEntry(date: Date(), snapshot: .empty, unavailable: false) }
    func getSnapshot(in context: Context, completion: @escaping (CampusEntry) -> Void) { completion(load(at: Date())) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<CampusEntry>) -> Void) {
        let now = Date(), current = load(at: Date())
        var dates = [now]
        if let term = current.snapshot.calendar {
            let events = CourseClock.occurrences(slots: current.snapshot.slots, term: term)
            dates += events.flatMap { [$0.start, $0.end] }.filter { $0 > now && $0 < now.addingTimeInterval(24 * 3600) }
        }
        let entries = Array(Set(dates).sorted().prefix(50)).map { CampusEntry(date: $0, snapshot: current.snapshot, unavailable: current.unavailable) }
        completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(3600))))
    }
    private func load(at date: Date) -> CampusEntry {
        do { return CampusEntry(date: date, snapshot: try WidgetSnapshotStore.shared().read(), unavailable: false) }
        catch { return CampusEntry(date: date, snapshot: .empty, unavailable: true) }
    }
}

struct CampusCardView: View {
    let entry: CampusEntry
    let kind: String
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(kind == "course" ? "下节课" : kind == "wallet" ? "校园钱包" : "寝室水电",
                  systemImage: kind == "course" ? "calendar" : kind == "wallet" ? "creditcard" : "bolt.fill")
                .font(.headline)
            if entry.unavailable { Text("请打开应用检查桌面卡片设置").font(.caption) }
            else if kind == "course" { course }
            else { balance }
            Spacer(minLength: 0)
            Text("点击打开湖院通").font(.caption2).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .containerBackground(.blue.opacity(0.08), for: .widget)
        .widgetURL(URL(string: "huyuantong://\(kind)"))
    }
    @ViewBuilder private var course: some View {
        if entry.snapshot.courseNeedsLogin { Text("登录已过期，请重新登录").font(.caption) }
        else if let term = entry.snapshot.calendar, term.start != nil {
            if let next = CourseClock.occurrences(slots: entry.snapshot.slots, term: term).first(where: { $0.end > entry.date }) {
                Text(next.name).font(.title3).bold().lineLimit(2).privacySensitive()
                Text(next.room).font(.caption).privacySensitive()
                Text(next.start, style: .date).font(.caption2)
                Text(next.start, style: .time).font(.caption)
                if next.start <= entry.date { Text("正在上课").font(.caption2) }
            } else { Text("本学期暂无后续课程").font(.caption) }
            if let updated = entry.snapshot.coursesUpdatedAt { updatedLabel(updated) }
        } else { Text("请同步课表并确认学期，再开启桌面卡片").font(.caption) }
    }
    @ViewBuilder private var balance: some View {
        if let card = kind == "wallet" ? entry.snapshot.wallet : entry.snapshot.utilities {
            if card.needsLogin { Text("登录已过期，请重新登录").font(.caption) }
            Text(card.title).font(.caption).lineLimit(1)
            Text(entry.snapshot.hideAmounts ? "••••" : card.value).font(.title3).bold().lineLimit(2).privacySensitive()
            if let updated = card.updatedAt { updatedLabel(updated) }
        } else { Text("请在应用内绑定并刷新，再开启桌面卡片").font(.caption) }
    }
    private func updatedLabel(_ date: Date) -> some View {
        VStack(alignment: .leading) {
            Text("更新 \(date.formatted(date: .abbreviated, time: .shortened))")
            if entry.date.timeIntervalSince(date) > 86400 { Text("缓存超过一天，请刷新") }
        }.font(.caption2).foregroundStyle(.secondary)
    }
}

struct CourseWidget: Widget {
    let kind = "campus.course"
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: CampusProvider()) { CampusCardView(entry: $0, kind: "course") }
            .configurationDisplayName("下节课").description("查看本地课表中的下一节课。")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}
struct WalletWidget: Widget {
    let kind = "campus.wallet"
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: CampusProvider()) { CampusCardView(entry: $0, kind: "wallet") }
            .configurationDisplayName("校园钱包").description("显示最近一次查询的余额，默认隐藏金额。")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}
struct UtilitiesWidget: Widget {
    let kind = "campus.utilities"
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: CampusProvider()) { CampusCardView(entry: $0, kind: "utilities") }
            .configurationDisplayName("寝室水电").description("显示最近一次查询的水电余量。")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}
@main struct CampusWidgets: WidgetBundle {
    var body: some Widget { CourseWidget(); WalletWidget(); UtilitiesWidget() }
}

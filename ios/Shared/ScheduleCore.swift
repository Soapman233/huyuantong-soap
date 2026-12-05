import Foundation

enum CourseParsing {
    static func weeks(_ raw: String) -> [Int]? {
        let normalized = raw.replacingOccurrences(of: "（", with: "(")
            .replacingOccurrences(of: "）", with: ")").replacingOccurrences(of: "，", with: ",")
            .replacingOccurrences(of: "；", with: ";").replacingOccurrences(of: "／", with: "/")
            .replacingOccurrences(of: "第", with: "").replacingOccurrences(of: "周", with: "")
            .replacingOccurrences(of: #"\s+"#, with: "", options: .regularExpression)
        let globalOdd = normalized.contains("单") && !normalized.contains("双")
        let globalEven = normalized.contains("双") && !normalized.contains("单")
        let parts = normalized.components(separatedBy: CharacterSet(charactersIn: ",;/、"))
        var result = Set<Int>()
        for part in parts {
            guard !part.isEmpty else { return nil }
            let odd = globalOdd || part.contains("单"), even = globalEven || part.contains("双")
            guard !(odd && even) else { return nil }
            let clean = part.replacingOccurrences(of: "(单)", with: "").replacingOccurrences(of: "(双)", with: "")
                .replacingOccurrences(of: "单", with: "").replacingOccurrences(of: "双", with: "")
            guard let range = numericRange(clean, limit: 30) else { return nil }
            for week in range where (!odd || week % 2 == 1) && (!even || week % 2 == 0) { result.insert(week) }
        }
        return result.isEmpty ? nil : result.sorted()
    }
    static func periods(_ raw: String) -> ClosedRange<Int>? {
        numericRange(raw.replacingOccurrences(of: "节", with: "").replacingOccurrences(of: "第", with: "")
            .replacingOccurrences(of: #"\s+"#, with: "", options: .regularExpression), limit: 12)
    }
    private static func numericRange(_ text: String, limit: Int) -> ClosedRange<Int>? {
        guard text.range(of: #"^[0-9]{1,2}([-–~至][0-9]{1,2})?$"#, options: .regularExpression) != nil else { return nil }
        let values = text.components(separatedBy: CharacterSet(charactersIn: "-–~至")).compactMap(Int.init)
        guard let first = values.first, let last = values.last, first >= 1, first <= last, last <= limit else { return nil }
        return first...last
    }
}

struct TermCalendar: Codable, Equatable {
    let monday: String // yyyy-MM-dd, campus timezone, independently confirmed by user.
    let weeks: Int
    static var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Shanghai")!
        calendar.firstWeekday = 2
        return calendar
    }
    var start: Date? {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Self.calendar
        formatter.timeZone = Self.calendar.timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        formatter.isLenient = false
        guard (1...30).contains(weeks), let date = formatter.date(from: monday),
              formatter.string(from: date) == monday, Self.calendar.component(.weekday, from: date) == 2 else { return nil }
        return date
    }
    static func make(date: Date, weeks: Int) -> Self {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = calendar.timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        return Self(monday: formatter.string(from: date), weeks: weeks)
    }
    func week(at date: Date) -> Int? {
        guard let start else { return nil }
        let days = Self.calendar.dateComponents([.day], from: start, to: Self.calendar.startOfDay(for: date)).day ?? -1
        guard days >= 0, days < weeks * 7 else { return nil }
        return days / 7 + 1
    }
}

struct ScheduleSlot: Codable, Equatable, Identifiable {
    let id: String
    let name: String
    let room: String
    let teacher: String
    let weekday: Int
    let first: Int
    let last: Int
    let weeks: [Int]
}

struct CourseOccurrence: Equatable, Identifiable {
    let id: String
    let name: String
    let room: String
    let start: Date
    let end: Date
}

enum CourseClock {
    // Matches the campus timetable already used by the Android frontend.
    static let starts = [495, 540, 600, 645, 690, 810, 855, 915, 960, 1080, 1125, 1170]
    static let ends = [535, 580, 640, 685, 730, 850, 895, 955, 1000, 1120, 1165, 1210]
    static func occurrences(slots: [ScheduleSlot], term: TermCalendar) -> [CourseOccurrence] {
        guard let start = term.start else { return [] }
        var result: [CourseOccurrence] = []
        for slot in slots where (1...7).contains(slot.weekday) && (1...12).contains(slot.first)
            && slot.last >= slot.first && slot.last <= 12 {
            for week in Set(slot.weeks) where (1...term.weeks).contains(week) {
                guard let day = TermCalendar.calendar.date(byAdding: .day, value: (week - 1) * 7 + slot.weekday - 1, to: start),
                      let begin = TermCalendar.calendar.date(byAdding: .minute, value: starts[slot.first - 1], to: day),
                      let end = TermCalendar.calendar.date(byAdding: .minute, value: ends[slot.last - 1], to: day) else { continue }
                result.append(CourseOccurrence(id: "\(slot.id)-\(week)", name: slot.name, room: slot.room, start: begin, end: end))
            }
        }
        return result.sorted { $0.start == $1.start ? $0.id < $1.id : $0.start < $1.start }
    }
    static func reminders(slots: [ScheduleSlot], term: TermCalendar, now: Date, minutes: Int, limit: Int = 60) -> [CourseOccurrence] {
        guard [5, 10, 15, 30].contains(minutes) else { return [] }
        let horizon = now.addingTimeInterval(28 * 86400)
        return Array(occurrences(slots: slots, term: term).filter {
            $0.start.addingTimeInterval(-Double(minutes * 60)) > now && $0.start <= horizon
        }.prefix(max(0, min(limit, 60))))
    }
}

import XCTest
@testable import Campus

final class ScheduleCoreTests: XCTestCase {
    func testWeekGrammarAndParity() {
        XCTAssertEqual(CourseParsing.weeks("1-3周/6-8周"), [1, 2, 3, 6, 7, 8])
        XCTAssertEqual(CourseParsing.weeks("1-5周(单),6-10周(双)"), [1, 3, 5, 6, 8, 10])
        XCTAssertEqual(CourseParsing.weeks("1-4,6-8周（双）"), [2, 4, 6, 8])
        for raw in ["", "123周", "1-99周", "0周", "8-1周", "1周待定", "1周//2周"] { XCTAssertNil(CourseParsing.weeks(raw), raw) }
        XCTAssertEqual(CourseParsing.periods("第10-12节"), 10...12)
        XCTAssertNil(CourseParsing.periods("12-15"))
    }
    func testCampusCalendarBoundariesAndInvalidDates() throws {
        let term = TermCalendar(monday: "2026-09-07", weeks: 20)
        let start = try XCTUnwrap(term.start)
        XCTAssertNil(term.week(at: start.addingTimeInterval(-1)))
        XCTAssertEqual(term.week(at: start), 1)
        XCTAssertEqual(term.week(at: start.addingTimeInterval(7 * 86400)), 2)
        XCTAssertNil(term.week(at: start.addingTimeInterval(140 * 86400)))
        XCTAssertNil(TermCalendar(monday: "2026-09-08", weeks: 20).start)
        XCTAssertNil(TermCalendar(monday: "2026-02-30", weeks: 20).start)
    }
    func testOccurrencesAndRemindersNeverSchedulePastOrUnconfirmedDates() throws {
        let term = TermCalendar(monday: "2026-09-07", weeks: 20)
        let start = try XCTUnwrap(term.start)
        let slot = ScheduleSlot(id: "one", name: "数学", room: "A101", teacher: "示例", weekday: 1, first: 1, last: 2, weeks: Array(1...20))
        let events = CourseClock.occurrences(slots: [slot], term: term)
        XCTAssertEqual(events.count, 20)
        XCTAssertEqual(events[0].start, start.addingTimeInterval(495 * 60))
        XCTAssertEqual(events[0].end, start.addingTimeInterval(580 * 60))
        let planned = CourseClock.reminders(slots: [slot], term: term, now: start, minutes: 10)
        XCTAssertEqual(planned.count, 4)
        XCTAssertFalse(CourseClock.reminders(slots: [slot], term: term, now: events[0].start.addingTimeInterval(-60), minutes: 10).contains { $0.id == events[0].id })
        XCTAssertTrue(CourseClock.reminders(slots: [slot], term: TermCalendar(monday: "bad", weeks: 20), now: start, minutes: 10).isEmpty)
    }
    func testPracticeAndOldCacheCompatibility() throws {
        let json = Data(#"{"kbList":[],"sjkList":[{"kcmc":"实习","qsjsz":"第10周","jsxm":"示例"}]}"#.utf8)
        XCTAssertEqual(try AcademicTimetable.parse(json, year: "2026", term: "3").practice?.first?.name, "实习")
        let old = Data(#"{"cookies":[],"timetable":{"year":"2026","term":"3","fetchedAt":0,"courses":[]}}"#.utf8)
        let decoded = try JSONDecoder().decode(CampusSnapshot.self, from: old)
        XCTAssertNil(decoded.calendar)
        XCTAssertNil(decoded.timetable?.practice)
    }
}

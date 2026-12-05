import SwiftUI

struct ScheduleWeekView: View {
    let table: AcademicTimetable
    let calendar: TermCalendar?
    @State private var week = 1
    @State private var selected: ScheduleSlot?
    private var maximum: Int { max(calendar?.weeks ?? 20, table.slots.flatMap(\.weeks).max() ?? 1) }
    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Button("上一周") { week = max(1, week - 1) }.disabled(week == 1)
                Spacer()
                Text("第 \(week) 周 / \(maximum) 周").accessibilityIdentifier("academic-week")
                Spacer()
                Button("下一周") { week = min(maximum, week + 1) }.disabled(week >= maximum)
            }.padding(.horizontal)
            if let current = calendar?.week(at: Date()) {
                Button("返回当前第 \(current) 周") { week = current }
            } else { Text("未确认学期或不在学期内，当前仅按周浏览").font(.caption).foregroundStyle(.secondary) }
            if table.slots.count != table.courses.count {
                Text("部分课程周次或节次无法解析，请返回列表查看原文；这些课程不参与提醒。").font(.caption).foregroundStyle(.orange).padding(.horizontal)
            }
            ScrollView([.horizontal, .vertical]) {
                Grid(horizontalSpacing: 2, verticalSpacing: 2) {
                    GridRow {
                        Text("节次").frame(width: 52)
                        ForEach(1...7, id: \.self) { day in Text("星期\(day)").frame(width: 112).font(.headline) }
                    }
                    ForEach(1...12, id: \.self) { period in
                        GridRow {
                            VStack {
                                Text("\(period)")
                                Text(String(format: "%02d:%02d", CourseClock.starts[period - 1] / 60, CourseClock.starts[period - 1] % 60)).font(.caption2)
                            }.frame(width: 52, height: 92)
                            ForEach(1...7, id: \.self) { day in
                                let courses = table.slots.filter { $0.weekday == day && $0.weeks.contains(week) && ($0.first...$0.last).contains(period) }
                                VStack(alignment: .leading, spacing: 2) {
                                    ForEach(courses) { course in
                                        Button { selected = course } label: {
                                            VStack(alignment: .leading) {
                                                Text(course.name).font(.caption).bold().lineLimit(2)
                                                Text(course.room).font(.caption2).lineLimit(1)
                                            }.frame(maxWidth: .infinity, alignment: .leading)
                                        }.buttonStyle(.plain)
                                    }
                                    if courses.isEmpty { Color.clear }
                                }
                                .padding(5).frame(width: 112, height: 92, alignment: .topLeading)
                                .background(courses.isEmpty ? Color.secondary.opacity(0.06) : Color.blue.opacity(0.14))
                                .clipShape(RoundedRectangle(cornerRadius: 8))
                            }
                        }
                    }
                }.padding()
            }
        }
        .navigationTitle("周课表")
        .onAppear { week = calendar?.week(at: Date()) ?? 1 }
        .sheet(item: $selected) { course in
            NavigationStack {
                Form {
                    LabeledContent("课程", value: course.name)
                    LabeledContent("教师", value: course.teacher)
                    LabeledContent("教室", value: course.room)
                    LabeledContent("时间", value: "星期\(course.weekday) · \(course.first)-\(course.last)节")
                    Text("周次：" + course.weeks.map(String.init).joined(separator: ", "))
                }.navigationTitle("课程详情").toolbar { Button("关闭") { selected = nil } }
            }
        }
    }
}

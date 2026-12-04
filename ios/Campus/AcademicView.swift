import SwiftUI

@MainActor
final class AcademicModel: ObservableObject {
    @Published var snapshot: CampusSnapshot?
    @Published var message: String?
    @Published var busy = false
    private let vault = CampusVault()
    init() {
        do { snapshot = try vault.read() }
        catch { message = CampusError.storage.localizedDescription }
    }
    func accept(_ cookies: [SessionCookie]) {
        do {
            let fresh = CampusSnapshot(cookies: cookies, timetable: nil)
            try vault.save(fresh)
            snapshot = fresh
            message = "网页登录完成，请选择学年学期后读取课表。"
        } catch { message = CampusError.storage.localizedDescription }
    }
    func refresh(year: String, term: String) async {
        guard !busy, var next = snapshot else { return }
        busy = true
        defer { busy = false }
        do {
            let (table, cookies) = try await AcademicClient.fetch(cookies: next.cookies, year: year, term: term)
            next.timetable = table; next.cookies = cookies
            try vault.save(next)
            snapshot = next
            message = nil
        } catch {
            message = error is CampusVaultFailure ? CampusError.storage.localizedDescription
                : (error as? CampusError)?.localizedDescription ?? CampusError.invalidResponse.localizedDescription
        }
    }
    func logout() {
        guard !busy else { return }
        do { try vault.clear(); snapshot = nil; message = "已清除本机教务会话和缓存。" }
        catch { message = CampusError.storage.localizedDescription }
    }
}

struct AcademicView: View {
    @StateObject private var model = AcademicModel()
    @State private var showLogin = false
    @State private var year = String(Calendar.current.component(.year, from: Date()))
    @State private var term = "3"
    var body: some View {
        NavigationStack {
            Form {
                Section("真实教务课表") {
                    Text("通过学校网页自行登录。应用不保存密码，会话和课表缓存保存在本机 Keychain。校外可能需要校园 VPN。")
                        .font(.footnote)
                    Button(model.snapshot == nil ? "登录教务网页" : "重新登录 / 切换账号") { showLogin = true }
                        .disabled(model.busy)
                    if model.snapshot != nil {
                        Button("清除本机账号和课表", role: .destructive) { model.logout() }.disabled(model.busy)
                    }
                }
                if model.snapshot != nil {
                    Section("查询学期") {
                        TextField("学年起始年份，例如 2026", text: $year).keyboardType(.numberPad)
                        Picker("学期", selection: $term) {
                            Text("第一学期").tag("3")
                            Text("第二学期").tag("12")
                        }
                        Button(model.busy ? "正在读取…" : "读取 / 刷新课表") {
                            Task { await model.refresh(year: year, term: term) }
                        }.disabled(model.busy)
                    }
                }
                if let message = model.message { Section { Text(message).foregroundStyle(.secondary) } }
                if let table = model.snapshot?.timetable {
                    Section("最近成功读取的课表") {
                        Text("\(table.year) 学年 · \(table.term == "3" ? "第一" : "第二")学期")
                        Text("更新时间：\(table.fetchedAt.formatted(date: .numeric, time: .shortened))").font(.caption)
                        Text("以下为缓存内容；刷新失败时保留。当前列表仅含固定周课表，实践课程暂未展示。")
                            .font(.caption).foregroundStyle(.secondary)
                        if table.courses.isEmpty { Text("所选学期没有固定周课程。") }
                        ForEach(Array(table.courses.enumerated()), id: \.offset) { _, course in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(course.name).font(.headline)
                                Text("星期\(course.weekday) · \(course.periods) 节 · \(course.weeks)")
                                Text("\(course.room)  \(course.teacher)").foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            .navigationTitle("教务课表")
            .sheet(isPresented: $showLogin) {
                NavigationStack {
                    CampusLoginView(completion: { cookies in
                        model.accept(cookies); showLogin = false
                    }, failure: { message in model.message = message; showLogin = false })
                        .navigationTitle("学校统一认证")
                        .toolbar { Button("取消") { showLogin = false } }
                }
            }
        }
    }
}

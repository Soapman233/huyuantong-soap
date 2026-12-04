# iOS 课表客户端（阶段二：教务会话）

此分支新增 SwiftUI + WKWebView 客户端，复用 Android 的网页资源和统一桥接接口。
「离线示例」加载合成课表，支持切周、课程详情和重新读取本地数据。
新增独立的「教务课表」列表入口，通过学校网页登录，读取指定学年的固定周课表。
未接入余额、手动课程编辑、通知、WidgetKit 或 TestFlight 分发。

## 教务会话与真实课表

1. 打开「教务课表」，点击「登录教务网页」，在学校 CAS 页面完成登录和验证码。
2. 仅在返回教务主页并取得教务域 Cookie 后保存会话。密码不进入应用原生桥或 Keychain。
3. 输入学年起始年份，选择第一/第二学期，再点击「读取 / 刷新课表」。
4. 课表按学校返回的星期、节次、原始周次展示；此阶段是列表，尚未接入离线示例的周网格。
   实践课程 `sjkList` 暂不展示，空列表仅代表没有固定周课程。
5. 重启可查看上次缓存；离线、会话过期、返回格式错误时保留上次内容和更新时间。
   会话过期需主动重新登录，不自动重试密码。
6. 「清除本机账号和课表」删除应用自己的会话及缓存，不代表注销学校其他设备的登录。

远程登录使用无持久化 WebView，且不注册应用原生桥；导航只允许学校 CAS、教务两个 HTTPS 域。
原生请求只向教务域发送其自身 Cookie，拒绝重定向。会话与课表在同一个 Keychain 条目中原子替换，
重新登录成功后清空旧账号课表；采用 `WhenUnlockedThisDeviceOnly`，不进行 iCloud Keychain 同步。
源码中没有密码、Cookie 或真实课表。Appetize 继续用于合成数据预览，真实账号验收使用自己的设备或受控 Mac。

### 验证状态

- 2026-12-04：用户确认阶段一 Appetize 验收通过（构建 `3db2570`）；此结论来自用户验收。
- 阶段二自动测试使用合成响应，覆盖域名限制、Cookie 隔离/过期、JSON 解析、错误状态、Keychain 和入口 UI。
- 学校实际 CAS 重定向、校园网络可达性、账号会话续期及真实课表结果仍需用户验证；不以离线测试代替真实登录验收。

## 在 Mac 构建

安装 Xcode（支持 iOS 17 SDK 或更新版本）及其 iOS 模拟器，完成 Xcode 首次启动。
安装 Homebrew 后，在仓库根目录执行：

```sh
brew install xcodegen
xcodegen generate --spec ios/project.yml
open ios/Campus.xcodeproj
```

选择 Campus scheme 与一个 iPhone 模拟器，运行。网页目录以 folder resource 直接引用
`app/src/main/assets/web/`，示例数据来自 `shared/fixtures/`；无需手动复制或维护第二份网页。
修改 `project.yml` 后重新生成工程。生成的工程不提交 Git，配置文件是唯一工程来源。

命令行验证（替换设备名为本机实际可用设备）：

```sh
xcrun simctl list devices available
xcodebuild -project ios/Campus.xcodeproj -scheme Campus \
  -destination 'platform=iOS Simulator,name=iPhone 16' CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test
```

模拟器构建使用本地 ad-hoc 签名（`CODE_SIGN_IDENTITY=-`），无需开发者证书；保留签名供 Keychain 权限识别，不能关闭签名。
真机需在 Xcode Signing 中配置自己的 Team 和可用 Bundle ID。
不要把证书、账号、签名材料提交仓库。尚无发布图标或商店配置，这不是可发布的 iOS 版本。

## 验收

- 飞行模式启动，显示「iOS 离线示例」与第一周的两门示例课程。
- 左右切周、点击课程查看详情、关闭详情、刷新及重启均可浏览。
- 不显示未实现的底部功能入口，双击空白课表提示暂不支持编辑。
- 旋转屏幕及不同 iPhone/iPad 尺寸检查安全区域；禁止加载远程页面获取原生桥权限。
- Android 构建、已有回归测试及新桥接测试必须继续通过。

Windows 可运行 `node --test scripts/reminder-ui.test.cjs scripts/platform-bridge.test.cjs`。
Swift/WKWebView 验证交给 macOS CI 或 Xcode；未实际执行的验证不能标记通过。
CI 对本分支及 main 的 push 生效，不创建 PR，不自动签名、发布或合并。

后续顺序：真实账号验收及周网格接入 → 钱包水电 → App Group + WidgetKit → 提醒与分发。


## Windows + 云端测试 + Appetize 免费预览

推送 iOS 分支后，在 Actions 的 `iOS offline client` 运行页下载：

- `ios-simulator-app`：解压 GitHub 下载的外层 ZIP 后，得到 `Campus.app.zip`、校验值与提交号。
  上传内层 **Campus.app.zip** 到 https://appetize.io/upload。它是 ARM64 + x86_64 模拟器包，不能安装到真实 iPhone。
- `ios-preview-media`：可直接在 Windows 查看 PNG 截图、MP4 录屏，以及 UI 测试附件。
- `ios-test-results`：完整测试日志和 Xcode 的 xcresult 报告。预览包生成成功不代表 UI 测试通过，需检查整个运行结果。

Appetize 需使用你自己的账号。先使用免费套餐，不配置付费计划或自动充值；免费额度和会话时长以其当前页面为准。
当前包只有合成课表，不包含真实账号数据。首次接入使用网页上传，不在仓库添加 Appetize API 密钥。
打开预览后检查离线标识、切周、课程详情和刷新。Appetize 不替代真机后台调度和 WidgetKit 完整验收。

CI 使用标准 Intel macOS 运行器，规避此前 ARM 容量不足造成的未启动失败；包仍包含 ARM 模拟器架构。
安装包产物保留 7 天、录屏和报告保留 3 天，降低存储占用。所有产物只上传 GitHub Actions，不自动发布到 Appetize。

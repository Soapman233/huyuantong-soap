# iOS 校园客户端（独立预览分支）

此分支新增 SwiftUI + WKWebView 客户端，复用 Android 的网页资源和统一桥接接口。
「离线示例」加载合成课表，支持切周、课程详情和重新读取本地数据。
新增独立的「教务课表」列表入口，通过学校网页登录，读取指定学年的固定周课表。
现已实现真实周网格、实践课程、钱包与水电缓存、WidgetKit 卡片和本地课程提醒；完整验证进度见 ROADMAP.md。
手动课程编辑不在本轮范围。TestFlight 上传依赖开发者账号，尚未发布。

## 教务会话与真实课表

1. 打开「教务课表」，点击「登录教务网页」，在学校 CAS 页面完成登录和验证码。
2. 仅在返回教务主页并取得教务域 Cookie 后保存会话。密码不进入应用原生桥或 Keychain。
3. 输入学年起始年份，选择第一/第二学期，再点击「读取 / 刷新课表」。
4. 可打开周课表，或查看完整原始列表和实践课程。周次无法解析的课程保留在列表中，不猜测时间。
   确认第一周星期一及学期周数后，才计算当前周、桌面下节课和提醒；按 Asia/Shanghai 时区计算。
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
swift scripts/ios-generate-icon.swift ios/Campus/Assets.xcassets/AppIcon.appiconset/AppIcon.png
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
不要把证书、账号、签名材料提交仓库。构建图标由仓库内矢量绘制脚本生成，分发步骤与发布前检查见 DISTRIBUTION.md。

## 验收

- 飞行模式启动，显示「iOS 离线示例」与第一周的两门示例课程。
- 左右切周、点击课程查看详情、关闭详情、刷新及重启均可浏览。
- 不显示未实现的底部功能入口，双击空白课表提示暂不支持编辑。
- 旋转屏幕及不同 iPhone/iPad 尺寸检查安全区域；禁止加载远程页面获取原生桥权限。
- Android 构建、已有回归测试及新桥接测试必须继续通过。

Windows 可运行 `node --test scripts/reminder-ui.test.cjs scripts/platform-bridge.test.cjs`。
Swift/WKWebView 验证交给 macOS CI 或 Xcode；未实际执行的验证不能标记通过。
CI 对本分支及 main 的 push 生效，不创建 PR，不自动签名、发布或合并。

## 余额、桌面卡片与提醒

「生活余额」支持趣智密码/短信登录，只保存会话，不保存密码。易校园使用独立官方登录网页，完成后读取服务 Cookie。
水电只查询官方账号已绑定房间；无绑定房间时先在官方应用绑定，再重新登录。选择房间后手动刷新。
切换账号或房间会清空相关旧余额，失败保留上次缓存并显示错误，不把空响应解释成 0 元。
当前不提供充值、设备开关、账单或 U净接入；第三方协议参照本项目 Android 实现，真实服务兼容性仍待账号验收。

在「卡片与提醒」开启摘要共享后，长按桌面添加「下节课」「校园钱包」「寝室水电」小组件，支持小号和中号。
App Group 只保存显示摘要，不保存 Cookie、手机号、密码。金额默认隐藏；关闭共享清空共享摘要。
卡片展示最近同步的数据及时间，系统决定实际更新时间，不在后台自动登录或承诺实时余额。

提醒需主动开启并授权通知，支持提前 5/10/15/30 分钟。按已确认学期安排未来 28 天、最多 60 条，
再次打开应用或刷新课表时重排；关闭或退出账号时取消。实践课程无固定节次，不自动安排通知。
系统权限、专注模式、长时间未打开应用及真实设备后台行为需要单独验收。


## Windows + 云端测试 + Appetize 免费预览

推送 iOS 分支后，在 Actions 的 `iOS offline client` 运行页下载：

- `ios-simulator-app`：解压 GitHub 下载的外层 ZIP 后，得到 `Campus.app.zip`、校验值与提交号。
  上传内层 **Campus.app.zip** 到 https://appetize.io/upload。它是 ARM64 + x86_64 模拟器包，不能安装到真实 iPhone。
- `ios-preview-media`：可直接在 Windows 查看 PNG 截图、MP4 录屏，以及 UI 测试附件。
- `ios-test-results`：完整测试日志和 Xcode 的 xcresult 报告。预览包生成成功不代表 UI 测试通过，需检查整个运行结果。

Appetize 需使用你自己的账号。先使用免费套餐，不配置付费计划或自动充值；免费额度和会话时长以其当前页面为准。
构建包不包含真实账号数据；Appetize 仅使用合成数据预览，不在公共云模拟器输入真实校园凭据。
首次接入使用网页上传，不在仓库添加 Appetize API 密钥。
打开预览后检查离线标识、切周、课程详情和刷新。Appetize 不替代真机后台调度和 WidgetKit 完整验收。

CI 使用标准 Intel macOS 运行器，规避此前 ARM 容量不足造成的未启动失败；包仍包含 ARM 模拟器架构。
安装包产物保留 7 天、录屏和报告保留 3 天，降低存储占用。所有产物只上传 GitHub Actions，不自动发布到 Appetize。

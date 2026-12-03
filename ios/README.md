# iOS 离线课表客户端（阶段一）

此分支新增 SwiftUI + WKWebView 客户端，复用 Android 的网页资源和统一桥接接口。
目前仅加载合成示例课表，显示显著的离线标识；支持切周、课程详情和重新读取本地数据。
未接入真实登录、余额、手动课程编辑、通知、WidgetKit 或 TestFlight 分发。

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
  -destination 'platform=iOS Simulator,name=iPhone 16' CODE_SIGNING_ALLOWED=NO test
```

模拟器构建不需要填写开发者签名；真机需在 Xcode Signing 中配置自己的 Team 和可用 Bundle ID。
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

后续顺序：真实教务与 Keychain → 钱包水电 → App Group + WidgetKit → 提醒与分发。

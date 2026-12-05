# 构建与分发交接

## 无账号可执行的检查

在 Mac 上按 README 生成图标和 Xcode 工程后：

```sh
xcodebuild -project ios/Campus.xcodeproj -scheme Campus -configuration Release \
  -destination 'generic/platform=iOS' -archivePath ios/build/Campus.xcarchive \
  CODE_SIGNING_ALLOWED=NO archive
```

这是设备架构编译验证，产物未签名，不能直接安装或上传 TestFlight。
CI 在模拟器测试通过后执行此检查；必须查看对应提交的运行结果，不能仅凭配置文件判定成功。
模拟器 ZIP 内应含 `PlugIns/CampusWidgets.appex`，Windows 可下载到 Appetize 进行合成数据预览。

## 用户自己的 Apple Team

1. 在自己的开发者团队注册应用 Bundle ID、Widget 扩展 Bundle ID、App Group。
2. 在 `project.yml` 将两个 Bundle ID 和 `CAMPUS_APP_GROUP` 改为该团队拥有的标识，重新生成工程。
3. 在 Xcode 为 Campus、CampusWidgets 设置同一 Team，启用自动签名；两者均绑定同一 App Group。
4. 先运行到自己的 iPhone，验证 Keychain、真实登录、跨进程卡片读取、锁屏与重启、通知权限及送达。
5. 选择 Any iOS Device，Product → Archive；Organizer 中 Validate App，再选择对应分发方式。
6. TestFlight 需要 App Store Connect 应用记录、签名权限、版本与递增 build number，上传后仍需处理 Apple 的检查。

不要导入未知证书，不把证书、provisioning profile、Apple 凭据或 App Store Connect 密钥放进 Git。
本仓库没有自动上传、自动发布或付费服务开通步骤。

## 发布前人工验收

- 学校真实账号：CAS 登录、学期切换、实践课、断网缓存、会话失效、切换账号无数据残留。
- 趣智与易校园：成功登录和错误提示、余额与官方一致、切换房间及退出后卡片缓存清除。
- 小组件：桌面添加三类卡片，小/中尺寸、深色模式、金额隐私、锁屏重启及点击路由。
- 提醒：真实时间送达、拒绝/撤销权限、关闭与注销取消、课表修改后不重复。
- iPhone/iPad：大字体、横竖屏、VoiceOver；图标与学校名称的使用授权由发布者确认。
- App Store 隐私问卷需按真实服务的数据处理行为填写；仓库声明了本机 UserDefaults 的 CA92.1 用途，
  不代表已完成第三方服务隐私审核。参考 [Apple 必需原因 API 文档](https://developer.apple.com/documentation/bundleresources/describing-use-of-required-reason-api)。

上述账号、真机和 Apple 审核条件未完成之前，不应称为可发布版本。

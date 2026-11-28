# 湖院通

一款为湖州学院学生打造的 Android 校园聚合应用（Kotlin + WebView H5），自用开源。

## 功能

- **课表**：正方教务同步，周视图滑动切换，今日高亮，自定义课程（长按删除、点击编辑），与桌面小组件数据互通
- **学习**：考试安排、成绩（含官方 GPA）、学习通作业（只读，不做签到/刷课/提交）
- **消息设置**：自动同步间隔（每次打开/半小时/一小时/六小时），上课提醒提前时间（5/10/15/20/30 分钟）
- **工作台**：校内网站聚合入口，一键直达
- **生活服务**：
  - U净饮水（余额 + 今日/本周/本月用水统计）
  - 趣智校园·洗澡（余额 + 用水记录，按月查看）
  - 易校园水电（电费/水费余额）
  - 进校码
- **桌面小组件**：
  - 4×2 课表组件（小米课程表风格：卡片式布局，上课中显示剩余分钟，上完自动切明日预告）
  - 2×2 下节课组件（大字显示下一节课名称和时间）
  - 一键添加（requestPinAppWidget）
- **上课提醒通知**：按设置提前分钟推送
- **多账号管理**：教务 / 学习通 / 趣智 / 易校园 / U净 各自独立绑定与解绑

## 技术要点

- 教务系统 CAS 单点登录逆向：AES-CBC 加密密码、WebFlow execution 状态推进
- 学习通 AES-CBC 密码加密（key=iv=u2oh6Vu^HWe4_AES）+ 课程/作业链路
- 趣智校园 V3 API（钱包/账单跨项目合并/使用码）
- 易校园（xiaofubao）shiroJID 会话 + 手机验证码登录
- U净（phoenix.ujing.online）订单列表 + 费率反推水量
- WorkManager 后台定时同步 + 上课提醒
- RemoteViews 卡片式小组件（RemoteViews 兼容性适配）
- R8 混淆（keep JS 桥 + kotlinx.serialization），release 包 2.4 MB

## 下载安装

- 最新安装包：[湖院通 1.6.1 (APK)](https://github.com/qingfeng72307/huyuantong/releases/latest)
- 全部版本见 [Releases](https://github.com/qingfeng72307/huyuantong/releases)

## 构建

```
JDK 17 · Android SDK 34 · Gradle 8.7

1. Android Studio 打开工程（local.properties 会自动生成）
2. ./gradlew assembleRelease   （或 assembleDebug）
```

## 免责声明

- 仅供学习交流与个人使用，请勿用于任何商业用途
- 所有业务操作（支付/充值/开阀/签到）请使用官方 App，本项目只做只读展示
- 逆向分析仅针对本人在校合法使用的账号，未绕过任何支付或鉴权
- 使用本项目产生的任何后果由使用者自行承担

## License

MIT
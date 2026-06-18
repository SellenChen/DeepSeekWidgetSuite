# DeepSeek Widget Suite

Android 桌面小组件应用，为 DeepSeek API 用户提供余额监控和用量统计。

| 项目 | 值 |
|------|-----|
| 包名 | `com.sellen.dsbalance` |
| 最低 SDK | 26 (Android 8.0) |
| 语言 | Kotlin |
| 构建 | Gradle 8.9 + AGP 8.7.0 |
| 版本 | 1.0 |

## 构建

```bash
export ANDROID_HOME="C:/Users/Sellen/Android"
cd DeepSeekWidgetSuite
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## 功能

### 余额组件 (2×2)
- 实时余额查询，颜色区分（绿/橙/红）
- API Key 加密存储
- 定时自动刷新

### 用量组件 (4×4)
- 日/周/月三页签切换
- 栈叠柱状图（Flash/Pro Token 区分）
- WebView 登录 + Cookie + Token 双重认证
- 独立刷新间隔

## 数据接口

| 接口 | 认证方式 |
|------|----------|
| `api.deepseek.com/user/balance` | API Key (Bearer Token) |
| `platform.deepseek.com/api/v0/usage/amount` | Session Cookie + Platform Bearer Token |
| `platform.deepseek.com/api/v0/usage/cost` | Session Cookie + Platform Bearer Token |

## 依赖

| 库 | 用途 |
|----|------|
| OkHttp 4.12 | HTTP 客户端 |
| kotlinx-serialization-json 1.7 | JSON 解析 |
| security-crypto 1.1 | 加密存储 |
| Material 1.12 | Material3 UI |

## 项目结构

```
app/src/main/java/com/sellen/dsbalance/
├── MainActivity.kt
├── PlatformLoginActivity.kt
├── data/
│   ├── DeepSeekApiService.kt
│   └── PreferencesManager.kt
├── model/
│   └── BalanceInfo.kt
└── widget/
    ├── balance/
    │   ├── BalanceWidget.kt
    │   └── BalanceUpdateReceiver.kt
    └── usage/
        ├── UsageWidget.kt
        ├── UsageData.kt
        ├── UsageDataProvider.kt
        ├── UsageChartRenderer.kt
        └── UsageUpdateReceiver.kt
```

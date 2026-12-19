# Freefall Android module

## English

This module ports the Freefall Android 0.3.0 UI and local safety gate into JARVIS as an Android library. `FreefallRoot` can be embedded in another Compose shell; it does not declare a launcher activity.

Risky actions still require explicit confirmation, disclosure consent is preserved, protected scopes can use Android biometrics, and notes/API keys remain in Android Keystore. The module does not grant unrestricted phone control, automatic calls, messages, or purchases.

Build and test from the JARVIS repository root:

```sh
./gradlew :freefall:assembleDebug :freefall:testDebugUnitTest
```

The upstream MIT license is retained in `LICENSE`.

## 中文

此 module 将 Freefall Android 0.3.0 的界面与本地安全网关移植为 JARVIS 的 Android-library module。`FreefallRoot` 可嵌入其他 Compose shell，不声明 launcher activity。

高风险操作仍需明确确认，数据去向同意、受保护范围生物识别、备注和 API 密钥的 Android Keystore 存储均保留。此 module 不提供不受限制的手机控制、自动通话、短信或购买。

在 JARVIS 仓库根目录运行：

```sh
./gradlew :freefall:assembleDebug :freefall:testDebugUnitTest
```

上游 MIT 许可证保留在 `LICENSE`。

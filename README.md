# 蓝色 · 蓝色星原自动日常 1.0.20 源代码

这是 Android App「蓝色」（包名 `com.blue.auto`）的源代码，已做分享前清理。

## 与 1.0.18 的差异

- 去掉了 `android.permission.INTERNET` 权限；合并后的 APK 权限中不再包含网络权限。
- 去掉了 `gradle.properties` 里的本机 Python/JDK/aapt2 路径。
- 版本号：1.0.20（versionCode 22）。
- 修复 `--daemon` 时间参数未校验导致非法值抛出 `ValueError` 的问题；新增 `tests/` 回归测试。
- 修正家园中枢右侧「牧场篮子」点击坐标，两个篮子都会尝试领取。

## 目录

- `Android/`：Android 工程
  - `app/src/main/java/com/blue/auto/`：Java 代码（无障碍服务、手势桥、界面、后台服务）
  - `app/src/main/python/`：内嵌 Python 代码
    - `blue_star_auto.py`：日常任务逻辑
    - `app_bot.py`：把 ADB 控制层换成 App 内无障碍桥
    - `blue_entry.py`：Chaquopy 入口与完成通知/振动
  - `app/src/main/res/`：图标、无障碍服务配置等资源
  - `app/requirements.txt`：Python 依赖（OCR、OpenCV、NumPy 等）
- `reference/blue_star_auto.py`：独立的 ADB 版脚本，供对照参考；App 实际运行的是 `Android/app/src/main/python/blue_star_auto.py`。
- `tests/`：daemon 时间参数校验与 App 桥接层的单元测试。

## 测试

```bash
python3 -m unittest discover -s tests -v
```

## 构建说明

- 未包含构建产物、`local.properties`、约 180MB 的第三方 `wheelhouse` 依赖缓存。
- 原工程构建配置使用了 `wheelhouse` 离线安装 Python 依赖；换环境需要补齐 `Android/wheelhouse`，或修改 `Android/app/build.gradle` 的 pip 配置后联网安装 `app/requirements.txt`。
- `Android/gradle.properties` 里的本机路径已被移除；构建时请自行设置 JDK 17、Python 3.14 及（如需要）aapt2 路径。
- 构建命令：`cd Android && ./gradlew :app:assembleDebug`。
- 运行 App 后需要开启「无障碍服务」，脚本才能自动操作游戏。
- 这是游戏日常自动化工具，使用时请自行确认游戏条款与账号安全。

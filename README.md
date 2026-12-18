# 蓝色 · 蓝色星原自动日常 1.0.23 源代码

这是 Android App「蓝色」（包名 `com.blue.auto`）的源代码，已做分享前清理。

## 1.0.23 的差异

- 版本号：1.0.23（versionCode 25）。
- 新增任务「游记手册」：清体力之后打开「普罗米利亚游记」，在「奖励」页和「任务」页分别点「一键领取」；某个页签没有「一键领取」时跳过，不判失败；不会点「解锁豪华版游记」。
- 任务顺序调整为 家园 → 种子 → 体力 → 游记手册 → 日常活跃。
- 主菜单识别到游记页面时会自动关闭，避免脚本卡在游记页。

## 1.0.22 的差异

- 版本号：1.0.22（versionCode 24）。
- 自动战斗：改为识别自动战斗按钮左侧的齿轮图标来判断是否开启（带 OCR 兜底）；等待结算期间持续监视，被关时重新点开。
- 自动领取宝箱倍率：每场战斗前通过齿轮把自动领取倍率设成本次目标（体力够 3 倍设 3 倍，否则设 1 倍），避免游戏在体力只够 2 倍时自动按 2 倍领取；设置失败会关闭自动战斗并停手。
- 清体力：战斗结束后核对实际体力消耗，发现超过本次目标倍率立即停手通知。
- 日常委托：选中「结晶萃取 IV」改为按右侧详情标题确认，并带重试，修复偶发误报。
- 日常活跃：进度数字滚动时重读确认 100；已领取的低档宝箱点击后没有弹窗不再判失败。

## 1.0.21 的差异

- 版本号：1.0.21（versionCode 23）。
- 家园右侧「牧场篮子」点击坐标修正为 2302,960，左侧主篮子保持已验证的 669,748。
- 种子仓库：队列已满时跳过放入小麦；长按拖动失败时改用「一键添加」兜底。
- 自动战斗：等待结算期间持续检查「自动战斗中」，检测不到时点击右上角重新开启。
- 去掉了 `android.permission.INTERNET` 权限；合并后的 APK 权限中不再包含网络权限。
- 去掉了 `gradle.properties` 里的本机 Python/JDK/aapt2 路径。
- 修复 `--daemon` 时间参数未校验导致非法值抛出 `ValueError` 的问题；新增 `tests/` 回归测试。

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

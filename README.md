# 蓝色 · 蓝色星原自动日常 1.0.42 源代码

这是 Android App「蓝色」（包名 `com.blue.auto`，版本 1.0.42 / versionCode 44）的源代码。

## 主要功能

- 后台虚拟屏运行游戏，手机可正常使用其他应用。
- 任务：家园收取、栗栗花小铺买种子、种菜（种子仓库入库）、清体力、游记手册、日常活跃。
- 任务页可勾选清体力基础/武器委托，以及 15 种「种菜优先种子」的先后顺序。
- 种菜优先种子：按勾选顺序把对应种子存入种子仓库，再补满 12 格；背包横条按卡面定位、弹窗标题识别，月麻额外支持蓝色图标定位。
- 清体力倍率：够 3 倍就 3 倍，不够 3 倍就 2 倍，都不够就 1 倍；1 倍不够用凝萃原初水滴，绝不使用红色秘虹晶。
- 游记手册在清体力之后、日常活跃之前执行；日常活跃领完任务奖励和宝箱后检查左下角进度，不是 100/100 就通知接管。
- 条件失败时立即停手、发通知并保存进度，人工接管后可从断点继续。

## 目录

- `Android/`：Android 工程（Gradle 9.6、Android Gradle Plugin 9.4、Chaquopy 17.2）
  - `app/src/main/java/com/blue/auto/`：Java 代码（界面、无障碍/Shizuku 桥、虚拟屏服务）
  - `app/src/main/python/`：内嵌 Python 代码
    - `blue_star_auto.py`：日常任务逻辑
    - `app_bot.py`：App 内桥接层
    - `blue_entry.py`：Chaquopy 入口与任务调度
  - `app/src/main/res/`：图标、无障碍服务配置等资源
  - `app/requirements.txt`：Python 依赖
- `reference/blue_star_auto.py`：同一份任务逻辑的独立 ADB 版脚本，供对照参考；App 实际运行 `Android/app/src/main/python/blue_star_auto.py`。

## 构建说明

- 未包含构建产物、`local.properties`、`__pycache__` 和约 180MB 的 `wheelhouse` 离线依赖缓存。
- `Android/app/build.gradle` 的 Chaquopy 配置默认从 `Android/wheelhouse` 离线安装 Python 依赖；换环境需要在 `Android/wheelhouse` 放入 wheel，或改成联网 pip 安装 `app/requirements.txt`。
- `gradle.properties` 已去掉本机 JDK / Python / aapt2 路径；构建时请按本机环境配置。
- 构建命令：`cd Android && ./gradlew :app:assembleDebug`。
- 运行时需要手机已安装并授权 Shizuku，且开启「后台虚拟屏」。
- 这是游戏日常自动化工具，使用时请自行确认游戏条款与账号安全。

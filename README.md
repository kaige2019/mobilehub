# MobileHub 2.5.11 · 局域网多系统连接管理器

自研 Android 端「门户外壳」，把局域网里分散的 Web / 低代码系统（OA、工单、报表、PDA 作业页……）收在一个 App 里：首页是系统清单，点一个进一个；不想手输 IP，还可以一键扫描同网段自动发现。

版本发布在 GitHub：<https://github.com/kaige2019/mobilehub>，App 内的「检查更新」直接从该仓库拉取。

> 本项目是**独立自研实现**，不包含、不修改、不反编译任何第三方商业客户端代码，也未复用其资源与逻辑，仅作为技术研究与企业私有化部署样例。

---

## 一、它解决什么问题

企业内网的系统往往散在十几台服务器上，端口各不相同，员工记不住也找不到入口。2.0 把「单服务器容器」改成「多系统门户」：

| 能力 | 说明 |
| --- | --- |
| 连接列表首页 | 卡片展示已添加系统（首字图标、名称、地址）；进页面时并发探测一遍，显示 **在线 / 离线 / 检测中** |
| 添加连接 | 名称 + 地址即存即用；只写 `IP:端口` 时自动补 `http://`，保存前做 2 秒 HEAD 连通性探测 |
| 局域网扫描（隐藏） | 默认不显示入口，在首页标题上**连点 6 下**才出现（本次运行有效）。扫描页顶部是**网段选择条**，可多选、可加自定义 `/24`，并发探测 6 个常见 Web 端口（80/8080/8000/5000/443/8888）；命中后读一次首页 `<title>` 作为**建议名称**，读不到就在添加时弹框让你命名，支持单个或全部添加 |
| 默认网段 | `192.168.1.0`、`192.168.50.0`、`192.168.60.0`、`172.39.0.0`、`172.40.0.0`，加上本机所在网段（自动，标记为「本机」） |
| 编辑与删除 | 每张卡片右侧菜单可改名、改地址、删除 |
| WebView 主容器 | 自定义顶栏、进度条、标题同步、返回键接管、深链入口 |
| JSBridge | 网页调用原生：扫码、定位、震动、剪贴板、Toast、换标题、打开设置 |
| 扫码 | Camera2 预览 + ZXing 解码，自绘取景框，支持手电筒与连续帧节流 |
| 文件上传 | 接管 `<input type="file">`，走系统文件选择器回传 URI |
| 文件下载 | 走系统 DownloadManager，带通知栏进度 |
| 会话保持 | Cookie 持久化 + Token 读写接口，进程重启不掉登录 |
| 错误兜底 | 主框架加载失败时展示可重试的错误页，区分断网与服务器异常 |
| 自动更新 | 设置页「检查更新」手动查，启动时 24 小时内静默查一次；版本清单与 APK 都放在 GitHub 仓库 `apk/` 目录，检测到新版即下载并调起系统安装器 |
| 安全策略 | 自签证书显式二次确认、明文流量可配置、AndroidManifest 最小权限 |

---

## 二、技术选型

- 语言：Java 17（无 Kotlin 运行时依赖，包体更小、编译更快）
- 构建：Gradle 8.7 + AGP 8.5.2
- 最低版本：Android 7.0（API 24），目标 API 34
- 依赖仅三个：
  - `androidx.appcompat:appcompat:1.7.0`
  - `com.google.android.material:material:1.12.0`
  - `com.google.zxing:core:3.5.3`
- 相机：Camera2 原生 API（不用第三方扫码库，便于替换与审计）

---

## 三、工程结构

```
MobileHub/
├─ app/
│  ├─ build.gradle                 # 包名、版本号、签名配置
│  ├─ proguard-rules.pro
│  └─ src/main/
│     ├─ AndroidManifest.xml
│     ├─ java/com/lowcode/mobilehub/
│     │  ├─ App.java               # Application 入口
│     │  ├─ ui/SplashActivity.java # 品牌启动页
│     │  ├─ ui/HomeActivity.java   # 系统列表首页（连接管理）
│     │  ├─ ui/AddConnectionActivity.java # 添加 / 编辑连接 + 连通性探测
│     │  ├─ ui/LanScanActivity.java      # 局域网扫描与批量添加
│     │  ├─ ui/MainActivity.java   # 主容器（WebView / 菜单 / 下载 / 上传）
│     │  ├─ ui/SettingsActivity.java     # 设置（缓存、会话、启动锁、关于）
│     │  ├─ ui/ScanActivity.java   # 扫码（Camera2 + ZXing）
│     │  ├─ ui/ScanOverlayView.java# 取景框绘制
│     │  ├─ ui/ServerSetupActivity.java  # 1.x 单服务器配置页（2.0 已停用，保留备查）
│     │  ├─ model/Connection.java  # 连接实体（id/name/url/最近使用/在线状态）
│     │  ├─ data/ConnectionStore.java    # 连接列表持久化（SharedPreferences + JSON）
│     │  ├─ net/LanScanner.java    # 局域网端口探测（96 线程 / 220ms 超时）
│     │  ├─ web/Bridge.java        # JSBridge 实现
│     │  ├─ web/NetworkState.java  # 网络状态
│     │  └─ util/Prefs.java        # 配置中心
│     └─ res/                      # 布局、图标、主题、字符串
├─ demo/bridge-demo.html           # 桥接能力演示页（可放到服务器上验证）
├─ keystore.properties             # 签名参数（release.jks 同目录）
├─ release.jks                     # 自签名密钥库
├─ build.ps1                       # 一键构建脚本
└─ local.properties                # SDK 路径
```

---

## 四、构建

### 1. 环境要求

- JDK 17
- Android SDK：platform-tools、platforms;android-34、build-tools;34.0.0
- Gradle 8.7（或直接用工程自带脚本）

### 2. 一键构建

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
# 或指定 debug
powershell -ExecutionPolicy Bypass -File .\build.ps1 -Task assembleDebug
```

产物：`app\build\outputs\apk\release\app-release.apk`

### 3. 换机器 / 换 SDK 路径

改两处：

- `local.properties` → `sdk.dir=D\:\\android-dev\\sdk`
- `build.ps1` 顶部三个变量（JDK / SDK / Gradle）

---

## 五、定制成你自己的 App

| 想改什么 | 改哪里 |
| --- | --- |
| 应用名 | `res/values/strings.xml` → `app_name` |
| 包名 | `app/build.gradle` → `namespace` 与 `applicationId`（两处一起改） |
| 版本号 | `app/build.gradle` → `versionCode` / `versionName` |
| 图标 | `res/drawable/ic_launcher_foreground.xml`（前景）+ `values/ic_launcher_background.xml`（底色） |
| 主题色 | `res/values/colors.xml` → `brand` / `brand_dark` / `brand_light` |
| 预置系统 | `ConnectionStore.upsert()` 里写初始 `Connection` 对象 |
| 扫描端口 | `net/LanScanner.java` → `DEFAULT_PORTS` |
| 默认网段 | `util/Prefs.java` → `DEFAULT_SCAN_SUBNETS`（也可在扫描页界面直接加/删，存本地配置） |
| 扫描超时 / 并发 | `net/LanScanner.java` → `CONNECT_TIMEOUT_MS` / `THREADS` |
| 启动页文案 | `strings.xml` → `app_slogan` |

**改包名后必须重新生成签名**（否则与旧包冲突），命令见第九节。

---

## 六、JSBridge 接口

容器注入对象 `window.MobileHub`。同步方法直接返回，异步方法带 `callbackId`，结果通过 `window.__mhCallback(id, res)` 回传。

```js
window.__mhCallback = function (id, res) {
  // res = { code: 0, message: "ok", data: {...} }
  console.log(id, res);
};
```

### 同步接口

| 方法 | 返回 | 说明 |
| --- | --- | --- |
| `MobileHub.getVersion()` | string | 客户端版本号 |
| `MobileHub.getPlatform()` | string | 如 `android/13` |
| `MobileHub.getServer()` | string | 当前服务器地址 |
| `MobileHub.getToken()` / `setToken(t)` | string / void | 会话令牌读写 |
| `MobileHub.getUser()` / `setUser(u)` | string / void | 当前登录账号 |
| `MobileHub.isNetworkAvailable()` | boolean | 当前是否有可用网络 |
| `MobileHub.toast(msg)` | void | 原生 Toast |
| `MobileHub.setTitle(t)` | void | 覆盖顶栏标题 |
| `MobileHub.vibrate(ms)` | void | 震动（10–800ms） |
| `MobileHub.copyToClipboard(text)` | void | 写剪贴板 |
| `MobileHub.reload()` | void | 重载当前页 |
| `MobileHub.close()` | void | 关闭容器 |
| `MobileHub.openSettings()` | void | 打开客户端设置页 |
| `MobileHub.openUrl(url)` | void | 交给系统浏览器/其他 App 打开 |

### 异步接口

| 方法 | 回调 data | 说明 |
| --- | --- | --- |
| `MobileHub.scan(cbId)` | `{ text }` | 扫码，取消返回 code=1 |
| `MobileHub.getLocation(cbId)` | `{ latitude, longitude, accuracy }` | 最近一次定位 |

返回码约定：`0` 成功，`1` 用户取消，`2` 权限被拒，`3` 服务不可用，`4` 无数据，`5+` 具体异常。

---

## 七、验证步骤

1. 安装 APK，首启进入「我的系统」，空状态点「添加连接」。
2. 只填 `192.168.1.20:8080` 这种 IP:端口，保存时应自动补成 `http://192.168.1.20:8080`，并显示连通性探测结果。
3. 回到首页应出现该系统卡片；点卡片进入容器，确认页面加载、顶栏标题、返回键逐级回退正常。
4. 手机连同一个 Wi-Fi，点「扫描局域网」，扫描完成后逐个或「全部添加」。
5. 长按/点卡片右侧「⋮」测试编辑名称、删除。
6. 在容器页进设置，确认「当前系统」显示正确，点「切换」能回到列表。
7. 把 `demo/bridge-demo.html` 放到服务器目录，在容器里打开，逐项点按钮验证桥接。
8. 断网后进入，应出现错误页并可重试。

---

## 八、已知边界

- **扫描只做 TCP 端口连通性探测**，命中后再 GET 首页取 `<title>` 当建议名称（最多读 64KB、1.5s 超时）；标题取不到时列表显示 `IP:端口`，单个添加会弹框让用户命名，全部添加则用 `IP:端口` 落库。
- 读标题时对内网自签证书放宽了校验（**仅限这次探测请求**，业务访问仍走 WebView 的证书确认弹窗）。
- 扫描默认跑 1 个本机网段；2.5.2 起可多网段并发。跨网段能否扫到取决于本机到目标网段是否有路由（同一三层网关放行），同网段且有 AP 隔离时仍扫不到。
- 部分企业 Wi-Fi 开了 AP 隔离或客户端隔离，此时扫描将扫不到任何设备，属预期行为。
- 列表上的在线状态点目前只在探测/进入时更新，没有做后台周期轮询。
- 扫码解码在主线程之外做，但仍是逐帧轮询（180ms 节流），低端机上建议把分析分辨率降到 720p。
- 启动锁目前只持久化开关状态，生物识别弹窗未接入（`USE_BIOMETRIC` 权限已声明，可直接接 `BiometricPrompt`）。
- 未做多进程与推送；如需消息推送，建议接厂商通道（华为/小米/OPPO/vivo）。
- 未做 H5 离线包与增量更新，缓存策略依赖 WebView 默认。

---

## 九、重新生成签名

```powershell
& "D:\android-dev\jdk17\jdk-17.0.21.1+2\bin\keytool.exe" -genkeypair -v `
  -keystore release.jks -alias mobilehub -keyalg RSA -keysize 2048 -validity 10950 `
  -storepass 你的密码 -keypass 你的密码 `
  -dname "CN=YourCompany, OU=IT, O=YourCompany, L=Shenzhen, ST=Guangdong, C=CN"
```

同步修改 `keystore.properties` 中的 `storePassword` / `keyPassword`。**密钥库与密码请勿提交到公开仓库。**

### 当前发布证书（2.2.0 起）

- 文件：`release-2026.jks`，别名 `mobilehub`，密码见 `keystore.properties`
- 算法：RSA **4096** / SHA256withRSA，有效期 10,950 天（30 年）
- DN：`CN=MobileHub, OU=Mobile App, O=MobileHub Software, L=Shenzhen, ST=Guangdong, C=CN`
- SHA-256 指纹：`46:85:6D:75:30:F0:07:6B:76:66:6B:25:72:51:FB:47:7F:5D:06:47:15:EA:8F:67:81:5C:9B:3B:62:C1:CC:8E`
- 签名方案：**v1 + v2 + v3 全部通过**（v1 需要 `minSdk < 24` 才会生成，故 minSdk 定为 23）

> 换证书后签名不一致，**覆盖安装会失败**，需先卸载旧版本再安装。旧 `release.jks` 保留在工程内，仅用于回滚历史版本，勿再用于新包。

### 安装被系统拦住怎么办

APK 用的是**自签名证书**，这在 Android 上是正常的（所有非商店分发的应用都如此）。免费 CA（Let's Encrypt 等）只签发网站 TLS 证书，**不能用于 APK 代码签名**，所以不存在"给 APK 加个免费证书"这回事。装不上时按下面排查：

1. 允许「未知来源 / 安装未知应用」：设置 → 应用 → 特殊权限 → 安装未知应用，给文件管理器或浏览器授权。
2. 关闭「纯净模式 / 外部来源应用检查」：华为、荣耀的纯净模式会直接拦下非商店包。
3. Play Protect 提示「未知开发者」：选择「仍要安装」，或在 Play 商店 → Play Protect → 设置里临时关闭扫描。
4. 提示「应用未安装 / 解析包错误」：多为旧版本未卸载（签名不一致）或下载不完整，先卸载再重装。
5. 企业 MDM 管辖设备：需要把上面的 SHA-256 指纹加入白名单。

---

## 十、合规说明

- 本项目为原创实现，用于技术研究与自有系统打包；不含任何第三方商业客户端的代码、资源或商标。
- 若用于对外分发，请自行确认：应用名称与图标不侵犯他人商标；所连接系统的授权合法；收集设备信息的范围符合《个人信息保护法》与目标应用市场的审核要求。
- 明文 HTTP 默认放行，仅为内网自签场景便利，生产环境建议在 `xml/network_security_config.xml` 收敛为域名白名单。

---

## 十一、屏幕与触摸适配

### 1. 屏幕方向

除扫码页外，所有页面不再锁定竖屏。旋转屏幕**不重建 Activity**：首页重新排列数、WebView 保留页面状态与登录态（`configChanges` 覆盖 orientation / screenSize / screenLayout / smallestScreenSize / density）。

### 2. 布局按宽度自动分列

| 设备 | 最小宽度 | 列数 |
| --- | --- | --- |
| 手机竖屏 | 360–430dp | 1 |
| 平板竖屏 | 600–800dp | 2 |
| 平板横屏 / 触摸一体机 | 900dp 以上 | 2–3 |

列数 = ⌊(可用宽度 + 间距) ÷ (单列最小宽 + 间距)⌋，上限 3 列。末行不足一列时补占位，卡片不会被最后一张拉宽。相关数值全在 `dimens` 里，改 `conn_column_min_width` 即可调整断点。

### 3. 尺寸与触控热区

所有关键尺寸抽到 `res/values/dimens.xml`（手机）与 `res/values-sw600dp/dimens.xml`（≥600dp 自动生效）：

- 卡片最小高：76dp → 96dp
- 头像：44dp → 56dp；系统名称：15sp → 17sp
- 顶部图标按钮：48dp → 56dp（Material 建议触控目标 ≥48dp）
- 底部主按钮：52dp → 62dp

### 4. 触摸交互

- 卡片点击带 ripple 反馈
- **长按卡片**直接打开「编辑 / 删除」菜单，不必去点右侧小按钮
- 卡片可获得焦点，外接键盘 / 遥控器可用方向键选择、回车进入

### 5. 网页侧适配

- 开启双指缩放与双击缩放，隐藏系统自带的 +− 悬浮控件（会挡住内网页头）
- 平板 / 一体机按屏宽放大正文：600dp → 110%，800dp → 120%，1000dp → 130%；设置页「大屏字号放大」可关，手机始终 100%
- 旋转后字号与顶栏留白自动重算

### 6. 公共触摸屏模式

设置 → 触摸屏适配 → **沉浸全屏**：开启后隐藏状态栏、导航栏，以及容器页自带的返回 / 标题 / 菜单顶栏，网页整屏铺满；右上角保留一个半透明悬浮钮，点开可返回上一页、刷新、回首页、复制链接、进设置。从边缘上滑可临时唤出系统栏，防止使用者误退到桌面。

### 7. 有意不做

扫码页保持竖屏：相机预览方向按竖屏标定，横切会导致画面拉伸，要支持横屏扫码得重写预览比例换算，收益不大。

---

## 十二、看板轮播

车间、办公区大屏挂机展示用：把添加好的 BI 看板按顺序循环播放，每屏停 N 秒。

| 项 | 行为 |
| --- | --- |
| 入口 | 首页底部「轮播」按钮。**默认不显示**，需在 设置 → 触摸屏适配 → 「显示看板轮播」里主动打开；同时要求 **至少 2 个系统** 且 **屏幕最短边 ≥ 600dp**（手机不显示） |
| 顺序 | 按首页列表顺序循环 |
| 间隔 | 默认 10 秒/屏；设置 → 看板轮播间隔，可选 5 / 10 / 15 / 30 / 60 秒 |
| 暂停 | 由右下角浮窗菜单「暂停 / 继续」切换；暂停时屏幕中间浮出「已暂停 · 点一下继续轮播」，点提示块即可继续 |
| 状态条 | 顶部状态条默认隐藏，点一下屏幕呼出、3 秒无操作自动收起；显示「系统名 3/10 · 10 秒/屏」，底部细进度条走完即切下一屏 |
| 浮窗菜单 | 半透明小钮，可按住拖动到屏幕任意位置、松手固定，位置会被记住、下次进入仍在原处；菜单含：返回上一页、刷新、回到首页、暂停 / 继续、设置 |
| 常亮 | 轮播期间屏幕不自动熄灭（KEEP_SCREEN_ON） |
| 全屏 | 隐藏状态栏与导航栏；退出轮播、回首页走浮窗菜单 |

两个实现细节：

- **手势判定**：位移小于 12dp、按住时间小于 260ms 才算「点一下」，用于呼出 / 收起控制层；滑动翻页、拖拽页面不会误触发。
- **多页预加载**：每个看板对应一个独立 WebView，进入轮播时一次性预加载（最多缓存 6 个），切屏只做显隐切换、不再重新请求页面，避免切到下一屏白屏等待；超出 6 个时按需创建，控制内存。
- **单页失败不中断**：某个看板打不开时不会卡住，下一屏照常切换（不做重试弹窗，避免挡住展示）。
- **手机不支持**：手机屏幕上该开关置灰并给出提示，首页不会出现轮播入口；这是刻意的，轮播是给平板 / 触摸一体机挂机展示用的。

---

## 十三、自动更新（GitHub）

### 数据从哪来

只读两个公开链接，不需要 token、不需要登录：

| 用途 | 地址 |
| --- | --- |
| 版本清单 | `https://raw.githubusercontent.com/kaige2019/mobilehub/main/apk/latest.json` |
| 安装包 | `https://raw.githubusercontent.com/kaige2019/mobilehub/main/apk/MobileHub-<版本>.apk` |

`latest.json` 结构：

```json
{
  "versionCode": 5,
  "versionName": "2.3.0",
  "apk": "MobileHub-2.3.0.apk",
  "size": 4515314,
  "notes": "本次更新说明"
}
```

### 判断逻辑

比较 `versionCode` 与本地 `BuildConfig.VERSION_CODE`：远端更大才算有新版，避免同名版本反复提示。下载走 `apk` 字段拼出的 raw 链接，落到 `getExternalFilesDir("update")`，再经 FileProvider 交给系统安装器（`application/vnd.android.package-archive`）。

### 触发时机

- 设置页 →「检查更新」：手动，无论有没有新版都会给提示。
- 启动进入首页：静默检查，**每次冷启动都查一次**（2.4.1 起；此前是 24 小时一次）。只有存在新版本时才弹窗，无更新或网络失败都不打扰。
- 界面只显示版本号、包体大小和更新说明，**不显示任何下载地址或仓库信息**。

### 发布一个新版本的步骤

```powershell
# 1) 改 app/build.gradle 里的 versionCode / versionName（必须递增）
# 2) 一键构建 + 打标签 + 更新清单 + 推送
powershell -ExecutionPolicy Bypass -File .\release.ps1 -Notes "这次改了什么"
```

`release.ps1` 会依次：构建 → 校验 v1/v2/v3 签名 → 拷贝 APK 到 `apk/` → 重写 `latest.json` → `git commit` + `git push`。推送完成即生效，客户端下次检查即可拉到。

### 前提与边界

- 手机必须能访问 `raw.githubusercontent.com`（部分内网/运营商环境需要代理）。
- 首次更新时系统会要求打开「安装未知应用」权限，App 会引导跳转设置。
- 仓库里**不包含**签名密钥：`*.jks`、`keystore.properties` 都在 `.gitignore` 中；他人克隆后构建 release 会用 debug 签名。

---

## 十四、版本记录

| 版本 | 变更 |
| --- | --- |
| 2.5.11 | ① 轮播浮窗钮去掉三点图标，改为单一工具小图标。② 浮窗钮可按住拖动到屏幕任意位置、松手固定；位置持久化记忆，下次进入轮播仍停留在原位置。 |
| 2.5.10 | ① 轮播页顶部状态条与退出入口默认隐藏，点一下屏幕呼出、3 秒无操作自动收起，不再常驻遮挡看板。② 新增右下角浮窗菜单钮：返回上一页、刷新、回到首页、暂停 / 继续、打开设置；暂停/继续也可点中间提示块操作。 |
| 2.5.9 | ① 修复：首页底部按钮栏被设备系统虚拟导航栏遮挡，现在自动避让导航栏高度，按钮不再被压住。② 优化：看板轮播由单 WebView 每次切换重新加载，改为每屏独立 WebView 并在进入时预加载，切屏只做显隐切换、不再重新请求页面，消除切换时的白屏等待；最多缓存 6 个看板，超出按需创建以控制内存。 |
| 2.5.8 | 修复「无法全屏、顶部留有一条白色页眉」：此前「沉浸全屏」开关只隐藏系统状态栏 / 导航栏，容器页自带的返回 / 标题 / 菜单顶栏仍然显示。现开启全屏后该顶栏一并隐藏，WebView 整屏铺满；右上角新增半透明悬浮钮，可返回上一页、刷新、回首页、复制链接、进设置。另修复从设置页返回、旋转屏幕后系统栏与顶栏状态回弹的问题。 |
| 2.5.7 | 针对「装了 2.5.6 还是扫不到」增加定位手段：① 扫描页新增「扫不到目标？点这里自检」，输入 IP:端口 后直接给出本机网段、目标网段是否已勾选、该端口是否在扫描范围、TCP 连接结果（成功/被拒/超时/不可达）与 HTTP 状态码，并给出对应处理建议；② 单次探测超时 300ms → 600ms（Wi-Fi 下 ARP 未缓存时 300ms 容易假阴性）；③ 自检结果会列出当前扫描端口列表，便于核对。 |
| 2.5.6 | 修复「扫不到某个系统」：扫描端口由固定 6 个改为**可配置端口列表**（扫描页顶部新增端口条，点「＋ 端口」添加、点端口号移除），默认端口补入 **8899、8090**。此前只探测 80/8080/8000/5000/443/8888，像 `http://192.168.1.221:8899` 这类非标端口根本不在探测范围，因此永远扫不到。另：非标端口的标题读取增加 https 回退，内网 https 部署也能取到名称。 |
| 2.5.5 | 第二轮 bug 修复：① 手势返回 / Android 13 预测性返回会直接退出应用、跳过网页后退，改为统一走返回回调（有网页历史退一页，首页连按两次才退出）；② 扫描页把所有网段都取消勾选后点「重新扫描」，上一轮扫描仍在后台跑、进度条继续跳，现在会先停掉旧扫描；③ 更新下载中途离开页面仍在后台耗流量，还可能在已销毁的页面上弹安装器，改为立即中止且不再提示；④ 标题连点 6 下解锁扫描后，空列表状态的「去扫描局域网」提示不出现；⑤ 设置页当前系统未命名时显示 null。 |
| 2.5.4 | 一轮集中修 bug：① 列表/轮播顺序改回**添加顺序**（原来按「最近打开」排序，点开任一看板就会把它提到最前，轮播顺序跟着跳）；② 更新包「取消」真正生效（原来取消后仍然下完并弹安装器），下载完成校验文件长度；③ 自动更新源增加 **jsDelivr 镜像回退**（GitHub raw 在国内常超时），检查与下载都按 raw → jsDelivr 顺序尝试；④ 添加/编辑连接时的连通性探测信任自签证书（原来内网 https 会被误报「连不上」），并改用 GET+Range 而非 HEAD；⑤ 网页 https 证书确认弹窗支持返回键取消，且 handler 只被调用一次（原来可能卡住页面）；⑥ 首页探测结果改为全部完成才落盘一次，不再逐个重写配置。 |
| 2.5.3 | 修复「取消勾选网段后重新扫描仍扫到全部网段」：扫描改为**代次（generation）机制**，新一轮开始即作废旧线程，旧任务的结果与进度回调全部丢弃（此前 `cancel()` 把取消标记置真后立刻又置假，残留线程会复活继续回传）；本机网段的勾选状态也改为持久保存，取消后不再被扫。 |
| 2.5.2 | 局域网扫描支持**多网段**：内置 192.168.1.0 / 192.168.50.0 / 192.168.60.0 / 172.39.0.0 / 172.40.0.0，另自动带上本机所在网段；扫描页顶部新增网段选择条（点一下勾选/取消、长按移除、「＋ 添加网段」自定义 /24），多网段并发扫描（128 线程、300ms 超时），进度显示已扫/总探测数。 |
| 2.5.1 | 轮播改为**可选功能**：新增设置项「显示看板轮播」开关（默认关闭），首页不再默认出现轮播按钮；手机屏幕（最短边 <600dp）不显示入口、开关置灰并提示需平板/大屏。显示条件 = 开关开启 + ≥2 个系统 + 非手机屏。 |
| 2.5.0 | 新增看板轮播：首页「轮播」入口（≥2 个系统可见），按列表顺序每 N 秒切一屏（默认 10 秒，设置页可调 5–60 秒），点一下屏幕暂停 / 继续，顶部显示第几屏与间隔、底部倒计时进度，全屏常亮，单页失败不中断。 |
| 2.4.1 | 启动即检查更新（取消 24 小时节流）；升级弹窗、设置页与失败提示均不再出现下载地址 / 仓库信息。 |
| 2.4.0 | 屏幕与触摸适配：解除竖屏锁定（扫码页除外）、旋转不重建 Activity、首页按宽度 1/2/3 列、dimens 抽离并新增 sw600dp 尺寸、触控目标 ≥48dp、卡片长按菜单、ripple 反馈、WebView 双指/双击缩放与大屏字号补偿、设置页新增「大屏字号放大」「沉浸全屏」开关、manifest 声明 resizeableActivity 与 touchscreen 非必需。 |
| 2.3.0 | 新增自动更新（GitHub `apk/latest.json` + raw 下载 + 系统安装器），设置页「检查更新」、启动静默检查（24h 一次）；仓库公开在 kaige2019/mobilehub，签名密钥不入库。 |
| 2.2.0 | 「扫描局域网」改为隐藏入口（首页标题连点 6 下解锁，本次运行有效）；首页卡片新增 在线 / 离线 / 检测中 状态文案，进页面并发探测；换用新发布证书 `release-2026.jks`（RSA 4096 / SHA256withRSA / 30 年），并补出 **v1+v2+v3** 三套签名，minSdk 降到 23。**签名证书已更换，覆盖安装会失败，需先卸载旧版。** |
| 2.1.0 | 扫描命中后读取页面 `<title>` 作为建议名称；取不到名称时，单个添加会弹框让用户命名，全部添加回落 `IP:端口`。 |
| 2.0.0 | 架构从「单服务器容器」改为「局域网多系统门户」：新增连接列表首页、添加/编辑连接、局域网端口扫描与批量添加；删除原配置页入口；设置页「服务器地址」改为「当前系统」；签名补齐 v3。 |
| 1.0.0 | 首版：WebView 容器、JSBridge、Camera2 扫码、上传下载、错误兜底、设置页。 |



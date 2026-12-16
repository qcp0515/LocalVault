# 本地密码库 · LocalVault

Kotlin + Jetpack Compose + Material 3 的离线 Android 密码管理器。最低 Android 9 / API 28，编译和目标 SDK 为 36。运行时无需联网；首次构建需要下载依赖。

## 下载与安装

适用于 Android 9 及更新版本。[下载已发布的 APK](https://github.com/qcp0515/LocalVault/releases/latest) · [查看所有版本](https://github.com/qcp0515/LocalVault/releases)

1. 在手机上打开下载的 `LocalVault-*.apk`。如果系统询问是否允许当前浏览器或文件管理器安装应用，按页面提示授权。
2. 第一次安装时选择「安装」，打开应用后设置 PIN。已安装旧版时，先从旧版「设置 → 导出加密备份」保存文件和独立口令，再选择「更新」，保留原应用和已有条目。
3. 如果 Android 提示签名冲突，先保留原应用及备份，再核对安装包。

### 1.5.2 更新说明（构建 13）

- 在「设置 → 外观」新增「振动反馈」开关，默认开启。关闭后停用应用主动发出的反馈，包括长按条目时的轻振。系统键盘和生物识别弹窗仍由系统控制。
- 密码库打开、复制或保存成功时提供短促反馈，PIN 验证失败时使用不同的触感。生物识别成功后若在 350 毫秒内打开密码库，应用会跳过额外反馈，减少与系统提示连振的机会。
- 点按底栏标签时轻振一次。横拖开始时和经过各标签时逐格反馈，反向滑动可再次触发，松手选中同一落点时不重复振动。

使用 Android 系统触感接口，无需额外振动权限。实际效果取决于系统设置、设备和 Android 版本。

### 1.5.1 更新说明（构建 12）

- 优化浮动标签栏的玻璃外框。滚动时，卡片和文字在边缘呈现更明显的折射与轻微色散。浅色和深色模式分别调整了底色与高光。
- 按住底栏时外框轻微展开，高光随手指移动，松手后自然恢复。保留原有的胶囊回弹节奏、图标动画和滑动手势。
- Android 13 及以上支持实时折射。Android 12 和 12L 使用背景模糊，较早版本保留外框光影和按压反馈。

### 1.5.0 更新说明（构建 11）

- 调整底栏点按节奏，让玻璃胶囊随切换放大、轻微内收再回弹。慢拖保持形状，快拖时适度拉宽，高度最低与底栏外框齐平。急停或折返时平滑恢复，减少来回跳动。
- 拖动经过标签时只改变颜色和透镜效果，松手确认后仅落点图标播放动画。拖回原标签也可触发，横拖后在底栏上方或下方松手可取消。静止时图标和文字恢复原比例。
- 卡片、解锁封面和弹窗采用连续曲率圆角。
- 删除确认框直接显示条目名和删除后果。草稿、修改 PIN、备份与关联应用弹窗统一采用紧凑布局。屏幕较窄或字号较大时，按钮会按可用宽度调整排列。
- 统一保存、删除、复制、收藏、备份和安全设置等操作的提示样式。提示会避开浮动底栏，修改 PIN、备份和关联应用时的错误会在当前弹窗中显示。
- 密码生成器采用无刻度滑杆，拖动时实时显示长度，可在 8–64 位之间逐位调整。

### 1.4.0 更新说明（构建 7）

- 重新设计解锁页。转盘封面随主题色变化，PIN 和生物识别共用打开密码库的状态提示。
- 底栏支持点按和连续横拖。按住时玻璃胶囊伸出底栏，放大经过的文字与图标，Android 13 及以上还会显示边缘折射。松手切到最近的标签，滑出底栏松手可取消。
- 首页长按条目可复制用户名或密码、收藏、编辑和删除。详情页顶部「更多条目操作」也可编辑和删除，两个删除入口均会显示条目名称并要求确认。
- 新增成功后自动显示刚保存的条目。与新条目匹配的筛选条件会保留，挡住该条目的条件会清除。

### 1.3.0 更新说明

- 首页新增「常用」分组。收藏的账号置顶显示，支持按标题、用户名或域名搜索。详情页可分别复制用户名和密码。
- 新增系统自动填充。在原生应用和支持 Android 自动填充的浏览器登录时，可解锁密码库并选择匹配账号。
- 加密备份支持独立校验。设置中可查看上次成功导出的时间和此后发生变更的条目数。
- 调整首次解锁的页面过渡。验证期间使用示例行预排首页，当前会话的列表准备好后再显示。

### 使用自动填充

在本应用「设置 → 设置自动填充服务」中选择「本地密码库」。原生应用需先在条目详情中点「关联应用」，再选择手机上对应的应用。应用更新后按包名和签名证书复核身份。若有多个匹配账号，可在选择器中选择。

网站条目填写登录页的网址，例如 `https://login.example.com`。浏览器需要向系统提供 HTTPS 来源和字段信息；域名精确匹配，父域、子域和相似拼写分别处理。Chrome 的「设置 → 自动填充服务」可能还需选择使用其他服务，并按提示重启浏览器。名单包含 Chrome、Firefox、Edge、Brave 和三星浏览器的指定正式签名。各浏览器版本及网页表单对系统接口的支持有差异。

系统填充窗口在选中账号后直接把字段交给原登录表单。应用关联仅保存在本机；备份恢复到新手机后需重新关联。

## 已实现

- 条目的新增、查看、编辑和删除：标题、用户名、密码、网址、备注。
- 标题、用户名和域名子串搜索，网站 / 应用 / 银行卡 / 其他分类筛选。
- 8–64 位密码生成器，可选大写、小写、数字、符号；每个已选类别至少出现一次。
- 生成和编辑时显示离线强度估计。它不是泄露密码查询，也不是可靠的破解时间预测。
- Room + SQLCipher 整库加密，密码字段另用 AES-256-GCM 加密。
- 支持 6–64 位数字 PIN，独立随机盐和 PBKDF2-HMAC-SHA256，递增重试等待。
- 支持设备具备的强指纹 / 强面部识别，通过 CryptoObject 授权解密。
- 启动始终锁定；后台默认立即锁定，可设 1 / 2 / 5 分钟；息屏立即锁定。
- 敏感剪贴板标记、30 秒尽力清除、前台补查，不覆盖之后复制的其他内容。
- 加密 JSON 备份与事务导入；独立备份口令，同 ID 默认跳过，可明确选择覆盖。
- 靛蓝、松绿、紫罗兰、琥珀、石墨灰五种主题色，独立设置跟随系统、浅色或深色。

## 从源码构建（开发者）

需要 JDK 17、支持 AGP 8.13.2 的 Android Studio、Android SDK Platform 36 和 Build Tools 35.0.0。依赖版本集中在 `gradle/libs.versions.toml`，Gradle Wrapper 使用 8.13 并校验分发包 SHA-256。直接依赖均固定版本。

1. 在 Android Studio 打开本目录，等待 Gradle 同步。
2. 配置 Gradle JDK 为 17，在 SDK Manager 安装 API 36 与 Build Tools 35.0.0。
3. Android Studio 会生成 `local.properties`；命令行构建时手动设置 `sdk.dir` 为本机 SDK 路径。
4. Windows PowerShell：

   ```powershell
   .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   .\gradlew.bat :app:assembleDebugAndroidTest
   ```

   macOS / Linux 使用 `chmod +x gradlew` 后执行 `./gradlew`。

5. 在已开启 USB 调试的设备上安装：

   ```powershell
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

6. 在 Android 9 和较新 Android 的测试设备 / 模拟器上运行真实平台测试：

   ```powershell
   .\gradlew.bat :app:connectedDebugAndroidTest
   ```

Debug APK 仅用于验收。长期自用请通过 Android Studio 的 **Generate Signed Bundle / APK** 生成非 debuggable Release APK，并由你保管签名密钥。项目没有内置发布签名私钥或签名密码。后续升级必须使用相同签名；更换签名需要先导出备份。

此次提供的更新包使用经过 R8 优化的 Release 构建，并沿用此前个人安装包的调试签名以支持覆盖更新。源码不包含这把私钥。

Release 编译命令为 `.\gradlew.bat :app:assembleRelease`，未配置个人签名时产物为未签名 APK，不能直接安装。

## 三阶段实现

1. **骨架与加密层**：Gradle Kotlin DSL、Hilt、三层结构、Keystore 包装、PIN、字段加密、Room、SQLCipher、会话撤销及单元测试。
2. **界面与核心功能**：Compose 页面、条目 CRUD、搜索筛选、生成器、强度、主题、剪贴板。
3. **生物识别与备份**：认证绑定密钥、CryptoObject、后台宽限、息屏锁定、备份和事务恢复。

实际构建和测试结果见 [VALIDATION.md](VALIDATION.md)。代码已实现不等于所有设备上的功能均已验证；未运行的设备测试会单独标注。

## 架构

```text
app/src/main/java/com/localvault/
  domain/
    model/          条目、摘要、类别
    repository/     仓储接口
    security/       PIN 策略、重试、会话门禁、生成器、强度
  data/
    local/          Room 实体、DAO、SQLCipher 数据库工厂
    repository/     字段加密的仓储实现
    security/       密钥、PIN 封装、会话、Keystore、生物识别、剪贴板
    settings/       仅非敏感设置的 DataStore
    autofill/       Android 自动填充服务、应用签名与网站来源匹配
    backup/         便携备份加密、JSON 校验和事务导入
  ui/               Compose、ViewModel、Material 3 主题
  di/               Hilt 接口绑定和应用协程作用域
```

`ui → domain`，`data` 实现 `domain` 仓储接口；ViewModel 通过 Flow / StateFlow 暴露状态。平台会话与设置服务通过 Hilt 注入。数据库只在解锁会话中打开，没有一个永远打开的 Room 单例。

## 安全设计

### 密钥和加密分工

- Android Keystore 生成 AES-256 设备包装主密钥，应用不能导出其原始字节。有 StrongBox 时优先尝试，不可用时回退标准 Keystore；不声称所有设备都提供硬件级保护。
- 随机生成独立的数据库密钥和字段密钥。数据库密钥编码成 64 字节十六进制口令交给 SQLCipher，保留完整 256 位随机熵。
- 密钥包先由 PIN 派生密钥进行 AES-GCM 加密，再连同 PIN 校验记录由设备主密钥加密。
- PIN 使用 16 字节随机盐和 600,000 轮 PBKDF2-HMAC-SHA256 派生 256 位包装密钥。v2 校验值为带独立前缀和另一随机盐的 SHA-256 摘要，使用 `MessageDigest.isEqual` 比较。旧版凭证在原 PIN 完整验证并成功解封后原子更新，数据密钥不变。
- 设备主密钥本身不绑定系统认证，因为应用 PIN 不能授权系统锁屏认证密钥。PIN 的加密封装不是简单的界面布尔开关。
- 生物识别使用另一把每次操作都要求认证的 Keystore 密钥。仅接受 `BIOMETRIC_STRONG`。某些手机的普通人脸识别不能用于此流程。
- 每次 GCM 加密由密码学提供者生成新的 12 字节 nonce，使用 128 位 tag。密码字段 AAD 绑定 UUID、字段名和版本；移动密文到其他条目不能通过认证。
- SQLCipher 的页加密采用其自身 AES-CBC + HMAC 方案。AES-GCM 用于包装、字段和备份，不把 SQLCipher 误称为 GCM。

### 存储与会话

- Room 中密码列始终为密文 BLOB；标题、用户名、网址和备注受 SQLCipher 全库保护。
- 列表 DAO 不读取密码列。详情、复制和编辑才解密字段。
- 凭证封装存储在 `noBackupFilesDir`，通过 AtomicFile 更新。首建完成标记避免把丢失的已有数据库悄悄重建成空库。
- 错误密钥、篡改、丢失 Keystore 密钥或缺失迁移均失败关闭，不使用 destructive migration。
- 锁定同步撤销会话代号，后台关闭 Room，清零所持有的密钥数组；未完成的旧解锁不能重新激活会话，过期查询不能返回明文结果。
- 正在进行的数据库事务可能在锁定时完成，关闭会等待当前操作退出；访问资格立即撤销。事务导入在提交前再次检查会话。
- 屏幕离开前台后隐藏敏感 UI，丢弃编辑框、生成结果与 PIN 输入；仅明确保留的草稿可在解锁后从「新增」恢复。冷启动与进程重建始终锁定。
- PIN 连续失败 5 次后等待 30 秒，随后递增，最高 1 小时。失败记录被加密持久化；时钟倒退不缩短等待。持久化限速并非可信硬件计数器，系统时间操纵、文件回滚和 root 不在其保证范围内。

### 备份与恢复

导出的是 JSON 密文容器：格式、版本、KDF 名称及参数、盐、Base64 编码的 GCM 信封。条目 JSON 整体加密。容器允许公开的格式元数据，不包含明文条目。备份独立于原设备 Keystore，可换机导入。

使用 12–64 字符的独立长口令，建议多个随机词。忘记备份口令无法恢复。备份文件允许离线猜测，因此不可使用短数字 PIN 作为备份口令。

导入限制：1000 条、1 MiB 解密内容、1,500,000 字节外层文件；限制 JSON 嵌套层数，拒绝未知版本 / KDF 参数 / 非法长度 / 重复 UUID。全部认证和校验完成后才进入 Room 事务。默认跳过已有 UUID，只有勾选覆盖后才替换同 ID 条目。

使用系统文件选择器，不申请广泛存储权限。应用不联网，但系统文件选择器可能包含其他应用提供的云端位置；请自行选择本地目录。导出前已生成密文，文件选择器打开导致锁定不影响保存；导入返回后需要先解锁。进程在文件选择期间被终止时需重试，未完成的导出文件不能当作有效备份。

禁用系统备份并配置旧版与 Android 12+ 云备份 / 设备转移排除规则。Keystore 密钥不随卸载或换机保留；只拷贝数据库文件不能恢复。

备份时间在文件成功写入并关闭后记录。计数按不同条目统计，包含新增、修改、收藏状态变化和删除。同一条目多次修改只计一次。校验文件会验证口令、密文完整性和条目格式，并显示数量。

### 安全边界

- `FLAG_SECURE` 阻止常规截图和任务预览；不绕过用户已授权的恶意输入法、辅助功能、root 或系统级截取。
- 明文展示、编辑、复制与备份组装必须短暂存在于内存。尽量擦除字节 / 字符数组，但 JVM String、Compose 和密码学实现的内部副本不能保证彻底清除。
- 剪贴板使用随机归属标记，仅清除仍属于本应用的最新内容。后台读取限制、进程被杀和厂商行为意味着无法保证精确 30 秒；返回前台补查。Android 9 允许其他后台应用读取剪贴板，敏感标记也不阻止剪贴板历史软件留存。
- 备份、设备密钥和字段密钥使用不同用途的密钥 / AAD；没有硬编码主密钥或明文保存的密钥。
- 业务代码不打印密码、PIN、条目或备份内容；敏感模型覆写 `toString` 为 REDACTED。
- 无广告、遥测、联网崩溃上报或网络权限。公开依赖与测试通过不代表独立安全审计。

## 数据库演进

Room 当前为版本 3，`app/schemas` 保存了三个版本。Room 自动迁移 1 → 2 → 3，已有条目的收藏状态默认关闭。版本 3 加入收藏、应用关联和备份变更记录。旧备份仍可导入或单独校验。

## 参考

- [Android Autofill 服务](https://developer.android.com/identity/autofill/autofill-services)
- [Google 发布的浏览器签名列表](https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json)
- [Chrome 第三方自动填充设置](https://developer.chrome.com/blog/third-party-autofill-integration)
- [Android Keystore](https://developer.android.com/privacy-and-security/keystore)
- [BiometricPrompt 与 CryptoObject](https://developer.android.com/identity/sign-in/biometric-auth)
- [SQLCipher Android 集成](https://www.zetetic.net/sqlcipher/sqlcipher-for-android-migration/)
- [SQLCipher 加密设计](https://www.zetetic.net/sqlcipher/design/)
- [OWASP 密码存储建议](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
- [Android 剪贴板](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)

项目源码采用 [MIT 许可证](LICENSE)。第三方组件遵循各自许可证。源码中的测试 PIN、备份口令和测试密码均为合成样例，不用于应用运行时。

# 构建记录

## 2.2.0（构建 27）

[GitHub 正式版 v2.2.0](https://github.com/qcp0515/LocalVault/releases/tag/v2.2.0) 使用构建 27 的原始签名包，versionCode 为 27。发布附件 `LocalVault-2.2.0-update.apk` 与本地 `LocalVault-2.2.0-build27.apk` 内容一致，共 15,380,674 字节，SHA-256 为 `2884918b21155ad89af1dcef9b0f333f262b0bbab21d9d2459b6fcb719ff9f87`。

相对 2.1.0，新增手动续费金额待补入口，修复撤销与复购、跨年退款、账期重试、归档恢复及桌面组件刷新问题。构建 24–26 为中间测试记录，手动续费和补录行为以本节为准。

- 手动续费切换结果时保留金额、币种和「以后也用」开关。`SubscriptionRenewal.kt:67–73` 仅改三个 remember 的键，保留初始值、提交路径和非手动页行为。待补按所选币种记入 UnknownPaid.code，补全金额时默认沿用该币种。待补时 newCost 与 changePrice 均为 false，不改变订阅参考价或币种。
- 补全金额与更正支付共用日期检查。`SubscriptionHistory.kt:248–250` 对无关联账期、未另选有效期的记录，若把支付日改到原有效期之后，提示「请同时更正有效期」并阻止保存。支付日等于有效期仍可保存。
- 全量 JVM 200/200 通过，失败、错误、跳过均为 0。API 35 临时模拟器 6/6 通过。复用 `Build26ManualSheetTest.kt` 的表单与合成数据，新增 `manualDraftSurvivesResultSwitchAndSavesBothWays`（第 145 行）和 `fillAfterExpiryRequiresExpiryCorrection`（第 200 行）。既有断言未改。未做真机 Release、覆盖升级、正式密码库或备份恢复测试。

离线 assembleRelease、R8、lintVitalRelease 和 verifyReleaseOffline 通过。包名 `com.localvault`，minSdk 28，targetSdk 36。与构建 26 的 APK 逐行对比，Manifest 仅 versionCode 变化。5 项权限一致，无网络权限，allowBackup=false，usesCleartextTraffic=false，未开启 debuggable。v2 单签名证书 SHA-256 仍为 `b8ea76325c77e92d111453669148383a9cea14f74ba6eaacc44fa75c5c408ee2`。已核对 `work/build27-mapping.zip` 内唯一的 mapping.txt 与本次 R8 输出一致。

## 2.2.0（构建 26，本地构建包）

延续构建 25 未提交工作区，versionCode 从 25 升至 26。仅为手动「记录续费」接通金额待补，未提交、打标签、推送或发布。签名 Release `LocalVault-2.2.0-build26.apk` 共 15,380,678 字节，SHA-256 为 `bfcf579415bcf4a405c6282d11f957c9551af38f352fa2223bc0a8fc3ef525d0`。

### 手动续费

- `SubscriptionRenewal.kt:51,67–76,202–205,284–293` 在手动且非再次购买时提供「已扣款」「已付，金额待补」。切换保留自选有效期，待补隐藏金额、币种及永久改价选项，采用订阅币种。保留实际支付日、顺延及新有效期校验。常规续费、试用和再次购买沿用原流程。
- `SubscriptionRenewal.kt:81–98,116–124,145,156–169` 复用「确认已付」和原有 `record(emptyList(), paymentDay, currency, null, today, "手动续费")`、`applyManualRenewal`。沿用构建 25 快照、撤销与 `fillPayment`，没有改价时价格快照为空。详情、历史、净支出、日历、统计、月汇总及组件无需改。待补不计入净支出，统计单列待补，组件圆环计为已付一笔。

### 测试与核验

- 离线 JVM 200/200 通过，失败、错误、跳过均为 0。原 198 项及构建 24、25 的断言未改。`Build26ManualPaymentTest.kt:18,41` 新增 `pendingUndoRenewAndFillPreservesOrderAndDates`、`calendarNetAndWidgetCountUnknownOnceUntilFilled`。
- 独立 API 35 模拟器上 4/4 通过，包括 `Build25StorageTest` 3 项及 `Build26ManualSheetTest.kt:56` 的 `selectUnknownUndoRenewAndFillThroughHistory`。该交互用例单独复跑通过。使用 Debug 测试包、合成数据与 Android JSON 往返，实际操作续费页、历史列表、撤销确认和补全表单。临时 AVD 已移入回收站。
- 离线 `:app:assembleRelease`、R8、`:app:lintVitalRelease`、`:app:verifyReleaseOffline` 通过。包名 `com.localvault`，2.2.0（26），minSdk 28，targetSdk / compileSdk 36。v2 单签名，证书 SHA-256 为 `b8ea76325c77e92d111453669148383a9cea14f74ba6eaacc44fa75c5c408ee2`。与构建 25 的签名和 5 项权限一致，无网络权限，allowBackup=false，usesCleartextTraffic=false，未开启 debuggable。Room schema 4、迁移链及订阅 JSON 不变。`work/build26-mapping.zip` 内唯一文件与本次 R8 输出逐字节摘要一致。

### 未覆盖与待确认

未对 Release 做真机、覆盖升级、实际密码库写入、备份导入和回滚测试。详情页、统计页、日历和桌面组件未逐屏实测。独立复核发现，补录时若另将支付日改到原有效期之后且不改有效期，既有表单可能放行，是否拦截待确认。本次保留既有日期校验。P3-12 / Q2 主日期暂用重试日，P3-16 归档 AUTO 暂须先恢复再调整计划，两项仍待产品确认。P3-17 维持强停首击仅刷新。

## 2.2.0（构建 25，本地构建包）

延续构建 24 的未提交工作区。主仓库 HEAD 仍为 `7c30ca8`。本次未提交、打标签、推送或发布。签名 Release 为 `LocalVault-2.2.0-build25.apk`，共 15,380,678 字节，SHA-256 为 `efbf5761ff6e7314de001d01fdcf960a0dcab22a7fbf1d828fd2d31238400d72`。

### 订阅回归与修复位置

下列 Kotlin 文件位于 `app/src/main/java/com/localvault/ui/`，JVM 测试见 `Build25RenewalTest.kt`。

- A · `SubscriptionLedger.kt:262–279` 允许 MANUAL、STOP、PAUSED 在有效期仍匹配时恢复日期和锚点，保持原状态。独立改期不回退。测试为 `stopUndoKeepsStopAndRestoresJanuary`、`pauseUndoKeepsPauseAndRestoresJanuary`、`stoppedUndoThenResumeUsesOriginalAnchor`、`twoRenewalsUndoNewestFirstAfterStop`、`independentlyMovedStopOrPauseIsPreserved`。
- B · `SubscriptionModel.kt:59`、`SubscriptionRenewal.kt:33`、`SubscriptionStorage.kt:32,125,232`、`SubscriptionLedger.kt:262`、`SubscriptionHistory.kt:23,278,356`、`SubscriptionPurchases.kt:68`、`SubscriptionSnapshots.kt:33,143`。待补与实付共用撤销条件。补全保留六个可选字段、交易 ID 及依赖顺序，更正到期日同步后继快照。测试为 `pendingExtensionUndoRestoresJanuary`、`pendingPaymentDayUndoRestoresAnchor`、`pendingUndoThenRenewUsesOriginalGrid`、`twoPendingRenewalsUndoNewestFirst`、`filledRenewalKeepsSnapshotAndOrder`、`pendingSuccessorFollowsCorrectedPredecessor`、`fillPendingChainBeforePaidRenewalInEitherOrder`、`pendingStopAndPauseOnlyRollBackMatchingDates`、`legacyPendingWithoutSnapshotDoesNotGuessPriorDate`。
- C · `SubscriptionLedger.kt:82,103`、`SubscriptionDetails.kt:315`、`SubscriptionRenewal.kt:172`。独立保存的数值改价或币种变化会清除此前实付和待补记录的 appliedPrice / appliedCurrency。后来改回同值也保留独立设置。仅改小数位格式、仅更正手动续费的实付金额不清除标记。之后新续费仍可按自己的快照回退。测试为 `independentlyRestoredPriceSurvivesUndo`、`independentlyRestoredCurrencySurvivesUndo`、`formattingOnlyAndChainedRenewalsKeepRollback`、`editInvalidatesEarlierPaidAndPendingTariffsOnly`、`reopenWithNewPriceInvalidatesEarlierTariff`。
- Android 存储测试见 `Build25StorageTest.kt` 的 `oldUnknownJsonHasNoInventedSnapshot`、`pendingSnapshotSurvivesJsonFillAndUndo`、`independentEditStaysInvalidatedAcrossSaves`。使用合成记录在 app_process 运行，未覆盖设备上的应用。

### 构建与核验

离线全量 JVM 198/198 通过，原有 179 项、新增 19 项，失败、错误、跳过均为 0。构建 24 既有断言无修改。另在 shared-api35 使用 Android 的 org.json 执行 3 项测试，全部通过。离线 `:app:assembleRelease`、R8、`:app:lintVitalRelease`、`:app:verifyReleaseOffline` 均通过。

包名 `com.localvault`，versionName 2.2.0，versionCode 25，minSdk 28（Android 9），targetSdk / compileSdk 36。APK v2 签名验证通过，签名者 1 个，证书 SHA-256 为 `b8ea76325c77e92d111453669148383a9cea14f74ba6eaacc44fa75c5c408ee2`。相较构建 24，5 项权限完全一致，无网络权限，allowBackup=false，usesCleartextTraffic=false，未开启 debuggable。Room schema 4、1→2→3→4 迁移链与订阅 ledger=2 保持不变。本地归档 `work/build25-mapping.zip` 中唯一的 mapping.txt 与本次 R8 输出一致。

### 边界与待确认事项

- P3-17 保留强停后首击仅刷新。
- P3-12 / Q2 仍按重试日显示，主日期取原账期还是重试日待产品确认。
- P3-16 归档 AUTO 仍须先恢复再调整计划，是否支持直接改计划待产品确认。

手动续费页当前不提供“金额待补”选项，B 的复现范围是账本和存储，本次没有新增入口。旧记录缺少快照时不推测原值。未安装 Release，未实测覆盖升级、真机交互、强停首击或备份导入与回滚。

## 2.2.0（构建 24，本地构建包）

基于 `v2.1.0-build23`（`7c30ca8`）。本次仅本地验证，未提交、打标签、推送或发布。签名 Release 为 `LocalVault-2.2.0-build24.apk`，共 15,380,674 字节，SHA-256 为 `1d63d917bf993cfbd3c2563b331fcaae05da448169c50830a74bf1b66174cf2a`。

### 订阅与支付

- P1-1 改价后复购仍关联原购买，缺少关联 ID 的历史流水也检查后续购买。P1-2 手动续费后即使补录其他付款，也按快照恢复有效期。依赖旧有效期的购买和续费须从新到旧撤销。
- P2-3 按 Q6 本次指定口径，撤销时恢复该笔改变的锚点、参考价和币种。只在当前参考价和币种仍匹配该笔写入值时回退，保留之后独立改价。旧版未保存的原值不推断。P2-2 金额待补只追加待补记录，不修改已有实付，空列表不会越界。
- P3-18 全部年份保持“已记录净支出”。指定年份按支付日计入实付、按退款日扣减，分币种汇总，不重复计算跨年列表行。P3-11 生效日按重试日选择，保留原账期键。单次移动保留失败状态，重试跨期有冲突时引导先处理重试或选后续账期。
- P3-12（Q2）只加注释，保留卡片和详情的重试日显示。单个重试在 JVM 用例中返回一个同时带原账期与重试日的对象。界面两行的观察未实测，主日期及展示方式待确认。
- P3-13 复现恢复后多出 2 个旧待确认。归档恢复关闭未结期与重试，已结期保留可撤销窗口和原有效期，普通停续恢复不变。原 `stoppedManualAndArchivedSubscriptionsKeepTheirHistory` 要求恢复 2 月未结期，与新口径冲突。该断言改为仅出现 4 月账期，并增加交易保留断言。
- P3-14 未复现到期重复。当前到期已提前去重，恢复自动后同日账期与独立历史到期是两种事件。保留用例，未改事件逻辑。
- P3-15 复现仅改挂账期后后继快照仍为 2 月 28 日，应为 3 月 31 日。已按修改前依赖同步快照并校验有效期顺序。P3-16 已确认归档 AUTO 无可选账期，保留先恢复再调整计划的规则并增加提示。到期不续和已过期再购从原期限顺延时沿用锚点，固定 31 日从 2 月 28 日顺延至 3 月 31 日。
- 订阅 JSON 仍为 `ledger=2`。在实付上增加可选的 `oldAnchor`、`oldPrice`、`oldCurrency`、`appliedPrice`、`appliedCurrency`，在历史计划上增加可选的 `settledExpiry`，缺省均为 null。Room schema 4、1→2→3→4 迁移链和备份格式不变。

### 交互与桌面

- P2-1 只在前台、首页两组数据就绪且生命周期恢复后处理桌面请求和刷新。P3-17 同日更新也重新绑定点击。周组件丢失内存目标时重发脱敏布局，解锁后刷新。
- P3-01 恢复默认底色保留字色。P3-02 非法色号提示格式并禁止确认。P3-03 分段触控高度至少 48 dp。P3-04 使用弹层所在视图触发振动。P3-05 偏好写入在同一 Room 事务内重读当前行。
- P3-06 固定组件成功后通知已解锁的前台刷新。P3-07 保留前台跨日检查，设置页提示后台更新可能延迟，解锁可刷新。P3-08 无效启动请求清空旧目标。P3-09 按要求改为 7 至 93，原几何边界已有余量，未证实原图裁切。P3-10 通用图标按事件类型映射，试用结束使用到期图标。

### 核验

- 离线 `:app:testDebugUnitTest` 共 179 项通过，含原有 144 项和新增 35 项，失败、错误、跳过均为 0。新增账本 16 项、前置复现及扩展 7 项、桌面 7 项、控件与偏好 5 项。独立源码复核提出的混合撤销顺序、实付更正、跨期重试和归档重记边界已补测。
- `:app:assembleRelease`、R8、`:app:lintVitalRelease`、`:app:verifyReleaseOffline` 通过。包名 `com.localvault`，版本 2.2.0，版本码 24，最低 API 28，目标 API 36。APK v2 签名验证通过，唯一签名证书 SHA-256 为 `b8ea76325c77e92d111453669148383a9cea14f74ba6eaacc44fa75c5c408ee2`，与构建 23 一致。
- 合并后 5 项权限与构建 23 一致，含生物识别、指纹、通知、开机广播和应用自有动态接收器权限。无网络或读取网络状态权限，`allowBackup=false`，未开启调试，`usesCleartextTraffic=false`。复制后 APK 摘要一致，映射 ZIP 内唯一的 `mapping.txt` 与构建原文件摘要一致。
- Android 15 共享模拟器通过独立进程使用合成数据检查可选 JSON 字段、重读撤销、旧记录兼容、空参考价及归档后旧账期边界，共 5 项通过。使用调试构建中的代码，未安装或替换设备应用。未验证签名包覆盖升级、真机解锁冷启动、启动器固定组件与强停恢复、后台跨日刷新、实际振动和触控、真实并发写入、端到端备份导入及附件回滚。

## 2.1.0（构建 23）

[发布标签 v2.1.0-build23](https://github.com/qcp0515/LocalVault/releases/tag/v2.1.0-build23)。发布沿用验收通过的签名 APK，文件名为 `LocalVault-2.1.0-update.apk`，共 15,380,678 字节。

- 快捷入口、近期安排、月度收支各有固定浅色和深色。保留原有三个组件的类名，升级后这三款使用浅色。应用内配色只影响下一次添加。系统选择器提供六个独立入口。
- 近期安排可单独开启内置图标和订阅名称。旧版合并开关的值同时作为这两项的初值。金额仍独立控制。选择本机应用或私人图片时使用通用事项图标。关闭显示后清除旧详情，再按剩余授权刷新。
- 首字背景、首字字体及卡片颜色支持二维色板和竖向色相条，保留 RGB、六位色号和预览。绿色开关统一触感，避免与保存成功反馈重复。订阅账期、支付记录、统计及存储格式未改动。
- 144 项 JVM 测试通过。新增 4 项调色、3 项桌面显示和 2 项开关反馈测试。在 Android 15 模拟器独立渲染组件 XML 和 RemoteViews，22 组相同款式的系统日夜模式图片逐对一致。六张静态预览与对应尺寸的渲染图逐字节一致。
- 签名 Release、R8、`lintVitalRelease` 和 `verifyReleaseOffline` 通过。版本码 23，包名、签名、系统备份设置和权限与构建 22 一致。发布包 SHA-256 为 `1da79b565aa41ba2273db38c625c2cea90ca4ab041797fecc3727386002617ac`。
- 本轮自动化检查未覆盖真机升级、桌面启动器实际添加与刷新、调色拖动手感及设备振感。

## 2.1.0（构建 22）

- 包含构建 21 的变更。GitHub 标签为 [v2.1.0-build22](https://github.com/qcp0515/LocalVault/releases/tag/v2.1.0-build22)，应用版本名仍为 2.1.0。构建 20 保留原标签 `v2.1.0`。
- 补填的历史到期日可在日历定位原交易。过期卡片、详情和支付明细统一标注「已过期」，保留日期。订阅 JSON 增加可选的 `billingExpiry`，区分账期边界和独立到期，不改 Room schema。旧数据按已有信息判断。
- 月度明细切换支持位移、淡入淡出和高度过渡，遵循减少动态效果设置。三款小组件换为深浅纯色布局。月度收支圆环按已付、待确认、预计笔数绘制，退款只影响净额，跨币种不合计金额。
- 135 项 JVM 测试通过，新增 9 项订阅回归与 4 项月度小组件测试。离线 Release、R8、`lintVitalRelease`、`verifyReleaseOffline` 及签名验证通过。包名、签名、权限和备份配置与构建 21 一致，最低 API 28，目标 API 36。
- 在 Android 15 模拟器用示例数据单独渲染组件 XML，核对深浅色、窄尺寸和金额排布。本轮自动化检查未覆盖正式包安装升级、实际桌面刷新与点击或日历动画流畅度。

发布文件为 `LocalVault-2.1.0-update.apk`，共 15,356,646 字节。

SHA-256 `a20e17ec615f0e44e74d5f148e50d0bd7af8e00f820a9c9726277da60d12734a`

## 2.1.0（构建 21，本地测试包）

- 新增订阅默认每 30 天，原有订阅和草稿保留原周期。日历按交易定位卡片与付款明细，支付记录入口打开完整列表。旧付款缺少套餐名时可沿用当前套餐名，缺少可靠到期日时允许补填。
- 122 项 JVM 测试通过，含 16 项新增测试，覆盖跨月和同日交易、退款、金额待补、历史有效期、纠错撤销、临时调整账期及平闰年 30 天周期。
- 离线 Release 构建、R8、`lintVitalRelease`、`verifyReleaseOffline` 及 APK 签名校验通过。包名 `com.localvault`，最低 API 28，目标 API 36。签名及权限与构建 20 相同，未开启调试或系统备份。
- 构建 21 打包时未在模拟器或真机上验证覆盖升级、旧数据展示、窗口返回或操作流畅度。

本地安装包为 `LocalVault-2.1.0-build21.apk`，共 15,387,270 字节。

SHA-256 `ccd76b92569ff3fa046210d2772de7eb38504820e9f4bb9ccc3596c84b3a1240`

## 2.1.0（构建 20）

- 包名 `com.localvault`，最低 API 28，目标 API 36。沿用 2.0.0 的签名、权限和 Room 数据库结构版本 4。
- 离线 Release 构建通过，包括 R8、`lintVitalRelease` 和 `verifyReleaseOffline`。签名校验通过，未开启调试或系统备份，无网络或网络状态权限。
- 106 项 JVM 测试通过，覆盖跨月支付、再次购买、退款、更正、撤销、试用及短月规则。核对了 APK 内 484 个图标文件、2 个原生绘制的图标条目和 6 张桌面小组件预览图。
- 构建 19 在 Android 15 模拟器上检查了覆盖升级、订阅统计、详情切换和桌面组件。构建 20 由用户试用验收，未重复运行设备自动化测试。不同厂商桌面的预览及尺寸可能有差异。

发布文件为 `LocalVault-2.1.0-update.apk`，共 15,370,906 字节。

SHA-256 `c97f5f3b589759db713d2a83e204a55822cee22d608fbe846bad5599a861ae6d`

## 2.0.0（构建 18）

- 包名 `com.localvault`，最低 API 28，目标 API 36。使用 JDK 17、Gradle 8.13、AGP 8.13.2 和 Kotlin 2.2.21。
- 离线 Release 构建通过，包括 R8、`lintVitalRelease` 与 `verifyReleaseOffline`。APK 未开启调试，禁用系统备份，不含网络或网络状态权限。
- 通过 APK 签名校验，签名证书与 1.5.2 一致。核对了 228 条离线图标索引及其引用的图片资源。
- 数据库沿用 Room 自动迁移链 1 → 2 → 3 → 4。新版加密备份采用 v2 格式，并保留 v1 读取路径。
- 本次打包未运行单元测试或设备自动化测试。构建和包检查不代表所有系统版本、厂商设备及实际迁移场景均已验证。

发布文件为 `LocalVault-2.0.0-update.apk`，共 13,879,216 字节。

SHA-256 `216c943e59c3df4cc3aa9abe7e7e85447ad2b4f56fcba75f48cc3b7b9bda6f7c`

[查看 1.5.2 及更早版本的验证记录](https://github.com/qcp0515/LocalVault/blob/v1.5.2/VALIDATION.md)

# sleep-guard

入睡后把还在响的应用停掉的小工具。起因：HyperOS 的睡眠省电（`com.miui.powerkeeper`）在判定入睡后会清理后台，
但白名单是“正在出声的应用”——夜里放着喜马拉雅听书，系统就认为你在用，反而不关它。这个仓库是把那套逻辑拆开看清之后做的两个配套实现。

| 目录 | 平台 | 能做什么 | 状态 |
|---|---|---|---|
| `android/` | Android / HyperOS | 检测入睡后 force-stop 喜马拉雅（root）、无障碍点“强行停止”、抢音频焦点兜底 | 可直接装（`android/dist/SleepKiller-1.3.apk`） |
| `harmony/` | HarmonyOS NEXT | 检测入睡 + 尽力打断（AVSession 激活、压音量），**关不掉别的应用** | 源码工程，需自行签名 |
| `docs/` | — | HyperOS 4.0.5.0 睡眠自动停播链路的逆向复核报告 | — |

## 背景：系统侧是怎么做的

逆向 `OS3.0.7.0.WOCCNXM` 与 `OS4.0.5.0.XOCCNXM` 后确认的链路（详见 `docs/`）：

- `com.miui.powerkeeper` 的 `PhoneSleepModeController` 负责判定：息屏 30 分钟 + 静止 9 分钟（`STATIONARY_TIME_THRESHOLD=540s`）
  + 光照 ≤5 lux + 23:00–07:00；
- 判定成立后走 `clearApp()`：把 `getActivePkgList(ctx, 3)`（`ACTIVE_TYPE_AUDIO`，正在出声的 uid）作为白名单，
  交给 `ProcessConfig(15)` 做整体清理；
- 云端另有 `bugApps` / `unconditionalKillApps` 等按包名定点的名单，执行前都会先查 `isLockedApplication`（后台任务是否被锁定）；
- OS4 新增 `isAudioActiveWhenScreenOff`：灭屏时有音频活跃，直接放弃本轮清理。

所以“睡前在放音频”这件事，既是系统的豁免条件，也是这个工具的靶子。

## android/：SleepKiller

包名 `com.doubao.sleepkiller`，minSdk 26 / targetSdk 30，纯 framework Java，无 AndroidX、无 Gradle。

**判定**（界面里可改，默认值与系统参数对齐）：

- 息屏满 20 分钟（系统是 30 分钟，这里提前，跑在系统清理之前）；
- 静止满 9 分钟（加速度计，`|g-9.8|>0.6` 视为移动）；
- 光照 ≤ 5 lux；
- 23:00–07:00；
- 默认要求未充电。

另外动态注册 `com.miui.powerkeeper_sleep_changed`，系统愿意广播 `state=1` 就立刻触发。

**关闭手段**，按可用性自动降级：

1. root：`su -c "am force-stop com.ximalaya.ting.android"`；
2. 无障碍：打开应用详情页，点“强行停止/结束运行”再点“确定”（仅亮屏时有效）；
3. 兜底：请求 `AUDIOFOCUS_GAIN` 并保持 3 秒（多数播放器会自行暂停）+ `killBackgroundProcesses`。

**保活**（v1.3 重点）：

- 前台服务 + 常驻通知；
- `setExactAndAllowWhileIdle` 的 5 分钟心跳，`ReviveReceiver` 用广播接收——进程死了闹钟还在，到点把服务拉起来；
- `START_STICKY` + `onTaskRemoved` 补 15 秒复活闹钟；
- 开机 / 应用更新自恢复。

**编译**（不用 Gradle，只需 JDK 17 + Android build-tools + 一份 platform 的 `android.jar`）：

```bash
export JDK=/path/to/jdk-17
export BUILD_TOOLS=/path/to/build-tools/34.0.0
export ANDROID_JAR=/path/to/platforms/android-35/android.jar
bash android/build.sh
```

产物是 `SleepKiller.apk`，debug 自签名。

## harmony/：SleepGuard

ArkTS / Stage 模型工程，DevEco Studio 5.0+ 直接打开。

**能做的**：检测引擎与安卓版对齐——`display.getDefaultDisplaySync().state` 轮询灭屏、`@ohos.sensor` 取光照与加速度、
20 分钟/9 分钟/5 lux/夜间时段；长时任务用 `startBackgroundRunning(AUDIO_PLAYBACK)` 保活。

**做不到的**（接口级结论，核对过 OpenHarmony 6.0 SDK 的 public d.ts）：

- `@ohos.multimedia.audio` 没有 `requestAudioFocus`，只有本进程音频流的 `setInterruptMode`；
- `@ohos.multimedia.avsession` 只有 `createAVSession`，没有跨会话枚举与控制；
- `AudioVolumeGroupManager` 公开接口没有 `setVolume`，能调的只有 API 9 起 deprecated 且需 `ACCESS_NOTIFICATION_POLICY` 的老接口；
- `bundleManager` 一族没有任何 force-stop / kill 接口。

触发后只有两档尽力而为：激活自有 AVSession 尝试让系统打断、压媒体音量；都失败就如实落日志。

**编译**：DevEco Studio 打开 → Project Structure → 勾选自动签名（需华为账号）→ Run。若 SDK 是 5.0，
把 `build-profile.json5` 里的 `compatibleSdkVersion` 改成 `5.0.0(12)`。

## 已知局限

- 没 root 的 Android 设备上，“暂停播放”是现实可达的目标，“进程被杀”不是（Android 8+ 不允许跨应用 force-stop）；
- HyperOS 的 force-stop 与深度睡眠冻结可能连闹钟一起清掉，此时只能等下次解锁或开机；
- 鸿蒙侧只能当检测器与实验平台，真正停播得靠系统睡眠模式与喜马拉雅自带的定时关闭。

## 免责

仅供个人设备上的自用与学习，不做绕过系统安全机制的用途。改动系统行为前请自行评估风险。

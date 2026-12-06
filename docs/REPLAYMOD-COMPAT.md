# ReplayMod 兼容性报告（P0-A 源码级预研）

> 状态：**P0-A 完成（源码 + 字节码核验），P0-B 实机切片验证未开始**。
> 本文档只陈述**已核实的代码事实**与由此推导的方案；凡标注「待实测」的，均不得当作已知结论。

## 0. 核验对象与可复现信息

| 项 | 值 |
| --- | --- |
| 源码 | <https://github.com/ReplayMod/ReplayMod>，分支 `stable`，commit `6ad5bdf928a86a6d3c29d5b9a06fee051ccff7e3`（`version.txt` = 2.6.28） |
| 字节码 | 官方 `replaymod-1.12.2-2.6.24.jar`，SHA-256 `98ad0d9dcac1bb3d7a139444dec7c588c9b3e1e299db423d6ab4bc137769c122`（Modrinth CDN 分发） |
| 说明 | 2.6.24 在 GitHub 上**没有对应 tag**，因此算法以 2.6.28 源码为准；2.6.24 仅核对类/成员/常量是否一致（见 §3.3） |

下文代码引用格式为 `文件:行号`（相对 2.6.28 源码树）。

## 1. 结论摘要

1. **中途新建录制不可行，但不需要它。** ReplayMod 在**登录成功瞬间**（`handleLoginSuccess` HEAD）就把 `PacketListener` 挂进 netty pipeline，从那一刻起整段会话都在录；"开始/停止录制"实际只是**往文件里写标记**，不是启停录制。因此「整段录制 + 标记 + 断线后切片」不是变通方案，而是 ReplayMod 自身的原生机制。
2. **三场连续比赛 → 三份独立 `.mcpr` 可以实现**，且用的是 ReplayMod 自己的按钮同款标记序列（`GuiRecordingControls:46-61`）。
3. **切片是断线之后异步发生的**，在 `channelInactive` 里开新线程做，绝不能在比赛结束时假设 `.mcpr` 已存在。
4. **原始整段文件不会消失**：有标记时被移到 `replay_recordings/raw/`；无标记时也移到 `raw/` 且**不产出任何切片**。这同时给了我们"绝不误传整段"的天然保证。
5. **每个切片文件的初始世界状态由 `SquashFilter` 合成**（`MarkerProcessor:163-175`、`186-198`），这是"切片能单独打开"的实现基础；是否对所有维度/资源包都成立，**必须 P0-B 实测**。

## 2. 录制生命周期（1.12.2 侧）

**触发点**：`versions/1.12.2/.../MixinNetHandlerLoginClient.java:20-27`

```java
@Inject(method = "handleLoginSuccess", at=@At("HEAD"))
public void replayModRecording_initiateRecording(CallbackInfo cb) {
    ReplayModRecording.instance.initiateRecording(this.networkManager);
}
```

源码注释明确写了为什么不用 Forge 事件：`FMLNetworkEvent.ClientConnectedToServerEvent` 只在 Forge 握手之后触发，太晚。

**注入位置**（`ConnectionEventHandler:165-173`）：

```
pipeline: ... [decoder] ...
  addBefore(decoder, "replay_recorder_raw", packetListener)      // 原始字节
  addAfter (decoder, "replay_recorder_decoded", DecodedPacketListener) // 解码后
```

**关键事实**（`ConnectionEventHandler:66-194`）：

- 连接时即创建 `PacketListener`，文件名 `yyyy_MM_dd_HH_mm_ss.mcpr`（`:143`），写入 metadata（服务器名/版本/时间，`:149-155`）。
- `Setting.AUTO_START_RECORDING`（默认 `true`）**只决定是否写 `START_CUT@0`**，不影响是否录包：

```java
if (autoStart) {
    core.printInfoToChat("replaymod.chat.recordingstarted");   // :185-186
} else {
    packetListener.addMarker(MarkerProcessor.MARKER_NAME_START_CUT, 0);  // :188
}
```

→ 对本项目意味着：**无论用户怎么设置，整段会话都已在录**；我们需要关心的只有标记。

## 3. 标记系统

### 3.1 三个标记（`MarkerProcessor:38-50`）

| 常量 | 值 | 语义（源码注释原文） |
| --- | --- | --- |
| `MARKER_NAME_START_CUT` | `_RM_START_CUT` | Signals the start of a section which is to be cut from the replay. |
| `MARKER_NAME_END_CUT` | `_RM_END_CUT` | Signals the end of a section which is to be cut from the replay. |
| `MARKER_NAME_SPLIT` | `_RM_SPLIT` | Signals the point at which a replay is to be split into multiple replays. **If it is found in a section which is to be cut, that section will be cut from both replays.** |

### 3.2 写入 API（`PacketListener:464-497`）

```java
public void addMarker(String name) { addMarker(name, (int) getCurrentDuration()); }

public void addMarker(String name, int timestamp) { ... saveService.submit(... markers.add(marker); replayFile.writeMarkers(markers) ...) }

public long getCurrentDuration() { return lastSentPacket; }
```

三个必须记住的点：

1. **时间轴是录制内时间（毫秒），不是墙钟。** `lastSentPacket` 是"最近一个已写入包的时间戳"（`PacketListener:216-222`）。
2. **写入是异步但有序**：`saveService` 是单线程 `Executors.newSingleThreadExecutor()`（`:121`），提交顺序即落盘顺序。
3. **标记集合是 `HashSet`，读回时只按 `time` 排序**（`MarkerProcessor:72-73`）。同一毫秒内的多个标记，**顺序未定义**。

### 3.3 2.6.24 字节码核对

在 `replaymod-1.12.2-2.6.24.jar` 中确认存在：

| 类 | 确认到的成员 / 常量 |
| --- | --- |
| `com.replaymod.recording.ReplayModRecording` | 字段 `instance`、方法 `getConnectionEventHandler` |
| `com.replaymod.recording.handler.ConnectionEventHandler` | `getPacketListener`、常量 `_RM_START_CUT` |
| `com.replaymod.recording.packet.PacketListener` | `addMarker`（`(Ljava/lang/String;)V` 与 `(Ljava/lang/String;I)V`）、`getCurrentDuration` |
| `com.replaymod.editor.gui.MarkerProcessor` | `_RM_START_CUT` / `_RM_END_CUT` / `_RM_SPLIT`、`producesAnyOutput`、`getOutputSuffixes`、`apply` |
| `com.replaymod.recording.gui.GuiRecordingControls` | 三个标记常量全部存在（说明 2.6.24 已有同款按钮逻辑） |

## 4. 输出分段算法（`MarkerProcessor:71-111`）

`getOutputSuffixes` 是一个三态机：`NotYetWriting` / `Writing` / `Paused`，初值 `Writing`。

| 事件 | 当前态 | 迁到 |
| --- | --- | --- |
| `START_CUT` @ t=0 | Writing | **NotYetWriting**（"自动录制被关掉"的特例） |
| `START_CUT` @ t>0 | Writing | Paused |
| `END_CUT` | 任意 | Writing |
| `SPLIT` | Writing | 新增一个输出段，仍 Writing |
| `SPLIT` | Paused | 新增一个输出段，转 **NotYetWriting** |
| `SPLIT` | NotYetWriting | 忽略（该段本就没内容） |

收尾：`state != NotYetWriting` 时再补一个输出段（`:102-104`）。
`size == 1` 时不加后缀，沿用原名；多输出时命名为 `<name>_0.mcpr`、`_1`、`_2`…（`:106-110`）。

### 三场比赛的标记轨迹（本项目目标序列）

| 序 | 时刻 | 标记 | 状态 | 说明 |
| --- | --- | --- | --- | --- |
| 1 | 0 | `START_CUT` | NotYetWriting | 大厅不进证据 |
| 2 | 比赛1开始 | `END_CUT` | Writing | 文件 #0 开写 |
| 3 | 比赛1结束 | `START_CUT` | Paused | 文件 #0 停写 |
| 4 | 比赛2开始前 | `SPLIT` | NotYetWriting | 结束 #0，开 #1 空段 |
| 5 | 比赛2开始 | `END_CUT` | Writing | 文件 #1 开写 |
| 6 | 比赛2结束 | `START_CUT` | Paused | #1 停写 |
| 7 | 比赛3开始前 | `SPLIT` | NotYetWriting | 结束 #1，开 #2 |
| 8 | 比赛3开始 | `END_CUT` | Writing | #2 开写 |
| 9 | 比赛3结束 | `START_CUT` | Paused | #2 停写 |
| 10 | 断线 | — | Paused | 收尾补 `_2` |

→ 3 个输出，且每个文件只覆盖对应比赛窗口。

**这个序列不是我发明的**，它就是 ReplayMod"停止/开始录制"按钮的写法（`GuiRecordingControls:46-61`）：

```java
// 停止
int timestamp = (int) packetListener.getCurrentDuration();
if (!paused) packetListener.addMarker(MARKER_NAME_START_CUT, timestamp);
packetListener.addMarker(MARKER_NAME_SPLIT, timestamp + 1);
// 继续
packetListener.addMarker(MARKER_NAME_END_CUT);
```

注意其中 `timestamp + 1` —— 官方自己也在规避同毫秒排序问题。

## 5. 后处理（切片）时序

`PacketListener.channelInactive`（`:256-328`）：

1. 写 `duration`、保存 metadata。
2. `connectionEventHandler.reset()`，`packetListener` 置空（**这就是"录制结束"的唯一可靠信号**）。
3. 起新线程：`saveService.shutdown()` → `awaitTermination(10s)` → 关流。
4. `MarkerProcessor.producesAnyOutput(replayFile)`（`:286`）为假（没有任何 `_RM_` 标记）→ 整段文件移到 `raw/`，写一个 `.no_recover` 标记文件，**不产生切片**。
5. 否则 `replayFile.save()` / `close()`，若 `Setting.AUTO_POST_PROCESS`（默认 `true`，`:313`）→ `MarkerProcessor.apply(outputPath, progress)`。
6. 结束后 `presentRenameDialog(outputPaths)`（`:326`）：**用户可能在此改名**。

`apply`（`:113-266`）关键行为：

- 输入先**移动**到 `replay_recordings/raw/<name>.mcpr`（`:132-137`），输出写在 `replay_recordings/recording/`。
- 按标记遍历包流：`START_CUT` 开启 `SquashFilter`（丢弃该区间真实包），`END_CUT` 时把 squash 结果作为**单帧快照**写入（`:186-198`），`timeOffset` 累加被剪掉的时长。
- `SPLIT` 时结束当前输出文件，新文件在 **t=0 处写入 squash 快照**作为初始世界状态（`:163-175`）。
- 每个输出都写 metadata / markers / modInfo / 资源包索引（`:233-253`）。

**因此"切片能不能独立打开"取决于 SquashFilter 合成的快照是否足够**——这是 P0-B 的第一验证项，不能用源码推断代替。

## 6. 时间戳与顺序规则（Adapter 必须遵守）

| 规则 | 理由 |
| --- | --- |
| 成对标记至少差 1ms | 同毫秒顺序未定义（`HashSet` + 只按 time 排序） |
| `START_CUT` 在 `SPLIT` 之前 | 官方写法：`START_CUT@t` + `SPLIT@t+1` |
| 一律用 `addMarker(name)`（不带时间）或 `getCurrentDuration()` | 取录制时间轴，不要用 `System.currentTimeMillis()` 自行换算 |
| 标记时间允许"滞后于墙钟" | 服务端长时间静默时 `lastSentPacket` 会停在最后一个包；这只会让切点略微前移（多留），不会切进比赛 |
| 每场比赛的标记必须成对闭合 | 只有 `START_CUT` 没有 `END_CUT` → 该段不产出；只有 `END_CUT` → 状态错乱 |

## 7. Adapter 落地方案（基于以上事实）

**唯一接触 ReplayMod 的地方**：`replay/ReplayAdapter`。全部通过**受控反射**，不编译期依赖 ReplayMod（避免打包/重混淆问题）。

### 7.1 反射清单

| 目标 | 成员 | 用途 | 脆弱性 | 降级 |
| --- | --- | --- | --- | --- |
| `com.replaymod.recording.ReplayModRecording` | `static instance` | 入口 | 字段名 | 启动自检失败 → 禁用录制，仅日志+上传 |
| 同上 | `getConnectionEventHandler()` | 拿 handler | 方法名 | 同上 |
| `ConnectionEventHandler` | `getPacketListener()` | 判空即"无录制" | 方法名 | 同上 |
| `PacketListener` | `addMarker(String)` / `addMarker(String,int)` | 插标记 | 签名 | 同上 |
| `PacketListener` | `getCurrentDuration()` | 取切点时间 | 方法名 | 退化为 `addMarker(String)` |
| `com.replaymod.core.ReplayMod` | `folders`（`ReplayFoldersService`） | 取 `recording/`、`raw/` 目录 | 字段名 | 用默认路径 `replay_recordings/{recording,raw}` 兜底 |

**启动自检**：类存在 + 成员签名匹配 + 版本号匹配 `1.12.2-2.6.24`（`Loader` 的 mod 列表），任一不满足 → HUD 显示"ReplayMod 不兼容"，录制相关按钮置灰，并在诊断日志写明缺哪个成员。**不能静默降级成"假装在录"。**

### 7.2 每场比赛的调用序列

```
连接成功(login success 之后)
  └─ 确保 START_CUT@0 存在（大厅永不进证据）
match_start
  └─ END_CUT                      → 本场文件开始写入
match_end（服务端事件）
  └─ START_CUT                     → 本场文件停止写入
下一场 match_start
  ├─ SPLIT @ (t+1)                 → 结束上一场输出、开启空段
  └─ END_CUT                       → 新场次开始写入
断线
  └─ 等待后处理：raw/ 出现同名文件 + recording/ 出现新文件 + 大小稳定 + zip 可解析
```

### 7.3 输出文件归属

- 断线**前**对 `recording/` 做一次目录快照，断线后做差集 → 本次会话产生的新文件。
- 按名字后缀 `_0/_1/_2` 的自然顺序，与本地 `MatchTask` 的**开始顺序**一一绑定（顺序绑定，不做内容猜测）。
- 只有一个输出时无后缀（沿用原名），必须兼容这种命名。
- 用户可能在"重命名对话框"里改名 → 差值法不受影响，但**不能按名字匹配**。

### 7.4 必须写进 Adapter 的判定

- `packetListener == null` 且 `_RM_` 标记数为 0 → 本次会话无证据，任务标记 `NO_MARKERS`，不重试。
- 有标记但输出数 < 预期场次数 → 逐场标记 `PARTIAL`，写明"第 N 场未产出切片"。
- `AUTO_POST_PROCESS=false` → 只会有 raw 文件；提示用户开启，或标记 `POST_PROCESS_DISABLED`，**不得上传 raw**。
- 客户端崩溃（无 `channelInactive`）→ 下次启动扫描 `recording/` 里残留的 `*.mcpr`，交给用户/后台恢复流程，不静默删除。

## 8. 待实测清单（P0-B，必须真实运行）

1. Squash 生成的快照是否足以让 `_1` / `_2` 独立打开（含区块、实体、维度、资源包）。
2. 切点边界：比赛结束时 `START_CUT` 是否会切掉最后一帧关键画面（建议切点加 `+1` 保守余量，实测确认）。
3. 第二、三场比赛的 `SPLIT` 时间是否严格等于"上一场结束 + 1ms"，产出数量是否与标记数吻合。
4. 大厅内容是否 100% 不在任何切片中。
5. 空文件/极小文件出现的条件（例如两场间隔过短、`SPLIT` 后立即断线）。
6. 用户改名 / 关闭自动后处理 / 中途手动按 ReplayMod 的暂停键时的行为。
7. 服务端在 `match_end` 同时断线（无 `START_CUT`）时的产物形态。
8. 客户端崩溃恢复路径。

## 9. 兼容性矩阵

| Mod 版本 | ReplayMod | 结果 | 依据 |
| --- | --- | --- | --- |
| 0.1.0-alpha.x | 1.12.2-2.6.24 | 源码/字节码核验通过，运行时未验证 | 本文档 |
| — | 其它版本 | 不支持 | 未核验，启动自检直接拒绝 |

## 10. 复现步骤

```bash
git clone --depth 1 --branch stable https://github.com/ReplayMod/ReplayMod.git
# 关键文件
#   src/main/java/com/replaymod/recording/ReplayModRecording.java
#   src/main/java/com/replaymod/recording/handler/ConnectionEventHandler.java
#   src/main/java/com/replaymod/recording/packet/PacketListener.java
#   src/main/java/com/replaymod/recording/gui/GuiRecordingControls.java
#   src/main/java/com/replaymod/editor/gui/MarkerProcessor.java
#   versions/1.12.2/src/main/java/com/replaymod/recording/mixin/MixinNetHandlerLoginClient.java

curl -L -o replaymod.jar https://cdn.modrinth.com/data/Nv2fQJo5/versions/V8x1l1js/replaymod-1.12.2-2.6.24.jar
sha256sum replaymod.jar   # 98ad0d9dcac1bb3d7a139444dec7c588c9b3e1e299db423d6ab4bc137769c122
```

# Nac 发送域第一刀：复活死按钮 + 手工 Send 通到 socket

**日期**：2026-04-26  
**范围**：Nac Tab 发送域 + 连接域的 P0 修复（最小切片）  
**前置**：`/Users/fen/Desktop/tmp/nac_page_full_reverse.md` §4 §5 §7、`/Users/fen/Desktop/tmp/_nac_gap_send.md`、`/Users/fen/Desktop/tmp/_nac_gap_conn.md`

---

## 1. 目标

把 Nac 发送域上**最显眼的死按钮**接通：

| ID | 控件 | 当前状态 | 本刀目标 |
|---|---|---|---|
| 1024 | Send 按钮 | 只 pack 到 hex 字符串，不发包 | 把 packed bytes 真的写到当前 connected client socket |
| 1040 | Send/Auto | UI toggle 不传到 controller，永远=on | toggle off → 收包后只显示，不自动应答 |
| 1041 | Send/Pack | UI toggle，永远走 ISO8583 pack | toggle off → `onSend` 把下方编辑框 hex 直接当 raw bytes 发出 |
| 1341 | Send/BitName | toggle 死状态 | toggle on → `formatMessage` 行带 `t_iso8583.name` |
| 1020 | Close | `connected = !connected` 空动作 | 调 `closeCurrentClient()`，断当前 client，不停 listen |

明确**不在本刀范围**的（YAGNI 推到下一刀）：
- ARQC / ARPC / AcKey
- Plugin DLL / SPI
- RS232 整链
- SaveLog 文件 IO
- Recv/Ascii / Recv/Hex / HexLLVar
- Header 持久化、其它持久化字段
- Set AcKey / Set Plugin / Set Factor 模态
- 单 client vs 多 client 模型选择（保持当前 cached pool 实现）

---

## 2. 架构决定

**手工 Send 的语义**：Server 主动写当前 connected client（host simulator 范式，与原 PDA 一致）。**不**实现 client mode（PDA 自己去连别人）。

```
┌─────────────────────────────┐
│ NacPage (Compose)           │
│   onSend(bytes) ──────┐     │
│   onCloseClient ──┐   │     │
│   sendAuto, ──┐   │   │     │
│   sendPack,   │   │   │     │
│   BitName ────┤   │   │     │
└───────────────┼───┼───┼─────┘
                ▼   ▼   ▼
┌─────────────────────────────┐
│ NacServerController         │
│   start(cfg+enables)        │
│   sendNow(bytes): Boolean   │ ← 新
│   closeCurrentClient(): B   │ ← 新
└──────┬──────────────────────┘
       │
┌──────▼──────────────────────┐
│ NacTcpServer                │
│   sendToActiveClient(bs):B  │ ← 新
│   closeActiveClient(): B    │ ← 新
│   (per-client 写出 / SSL)   │
└─────────────────────────────┘

┌──────────────────────────────┐
│ NacAutoResponder             │
│   respond(req, autoEnabled)  │ ← 新参数
│      autoEnabled=false →     │
│      返回 NoMatch / Skip     │
└──────────────────────────────┘
```

---

## 3. 组件改动清单

### 3.1 `core/transport/NacTcpServer.kt`
- 维护 `activeClient: AtomicReference<ClientHandle?>` 弱句柄（保留对当前 socket + outputStream 的引用，每次 accept 替换；`handleClient` 退出时清空）。
- 新增 `fun sendToActiveClient(bytes: ByteArray): SendOutcome` —— 取 `activeClient`，按 `frameSpec.lengthFormat` 加长度头（**复用** `FrameCodec.encode`），写 `outputStream.write/flush`。线程安全（`synchronized(client.writeLock)`）。
- 新增 `fun closeActiveClient(): Boolean` —— 取 `activeClient`、调 `client.socket.close()`，**不动** listen socket / acceptor / pool。
- `SendOutcome` 枚举：`Sent / NoActiveClient / WriteFailed(cause)`。
- 多 client 当前是 cached pool，本刀**保留**多 client 模型；`activeClient` 选取规则 = "最近一次 accept 的那个"（最简实现，未来可改最长存活）。

### 3.2 `core/transport/NacServerConfig.kt`
- 不动字段。新加的 `enableAuto/enablePack/enableBitName` 属于 responder 级，不放这里。

### 3.3 `app/cross/pda/app/nac/NacServerController.kt`
- `start(cfg, ...)` 增 `responderConfig: ResponderConfig`（含 `autoEnabled: Boolean`），透传给 `NacAutoResponder`。
- 暴露 `fun sendNow(bytes: ByteArray): SendOutcome` —— 转发到 server。
- 暴露 `fun closeCurrentClient(): Boolean` —— 转发到 server。
- 暴露 `fun updateResponderConfig(autoEnabled: Boolean)` —— 不停服务热切换 Auto 开关（用户在 Listen 之后切换 Auto chip 时立即生效）。

### 3.4 `core/nac/NacAutoResponder.kt`
- 构造增 `autoEnabled: () -> Boolean`（lambda 让 controller 热切换）。
- `respond(req)` 顶部 `if (!autoEnabled()) return NacResponderEvent.Skipped` —— 转 `NacTcpServer.handleClient` 收到 Skipped 时不写回。
- 单元测试：`autoEnabled=false` 时不调 matcher。

### 3.5 `core/nac/.../formatMessage` 或 `app/.../NacPageState.formatMessage`
- 增 `withFieldName: Boolean` 参数。
- on=true 时格式 `Bit nn FieldName = value`；off=true 时 `Bit nn = value`。
- 字段名来自传入的 `Iso8583FieldProfile` 字段表。
- 同时影响 1035 接收显示与 1034 发送显示（共用 formatter）。

### 3.6 `app/cross/pda/app/ui/pages/NacPage.kt` + `NacPageState.kt`
- `onSend` 改成：
  ```
  if (sendPack) {
      bytes = packSend()           // 现有逻辑
  } else {
      bytes = Hex.decode(sendHex)  // raw 直发
  }
  controller.sendNow(bytes)
      .onSuccess { append log "→ tx ${bytes.size}B" }
      .onFailure { error "no active client" / "write failed" }
  ```
- `onConnectToggle` 改成 `controller.closeCurrentClient()`，并把 `connected` 状态从"用户切的 boolean"改成"`controller.hasActiveClient` 派生"。
- `sendAuto` toggle 调 `controller.updateResponderConfig(autoEnabled = sendAuto)`，启动时也用 `sendAuto` 初值。
- `sendBitName` 传给 `formatMessage`。
- `Client (1083)` 显示框：订阅 `NacResponderEvent`/`NacServerController` 的 client connected 事件，accept 后写入 `peer.address:port`，断开清空。**本刀做**（小工作量，提升体感）。

---

## 4. 数据流：手工 Send 一笔

```
用户在 1034 编辑 Bit list (Pack=on) 或 raw hex (Pack=off)
  → 点 Send (1024)
  → NacPage.onSend
  → if (Pack) NacPageState.packSend → bytes
    else      Hex.decode(sendHex)   → bytes
  → controller.sendNow(bytes)
  → server.sendToActiveClient(bytes)
  → 取 activeClient (AtomicReference)
  → 加长度头 (FrameCodec.encode using current frameSpec)
  → synchronized(writeLock) { out.write; out.flush }
  → 返回 Sent / NoActiveClient / WriteFailed
  → UI append log
```

**关键设计选择**：长度头编码**复用接收侧**的 `frameSpec.lengthFormat`（Recv 区的 BCD/Ascii/NoLen 同时控制 Send 路径），与原 PDA 行为一致（逆向 §1 重要事实第 7 条）。

---

## 5. 错误处理

| 场景 | 行为 |
|---|---|
| 没有 active client | `SendOutcome.NoActiveClient` → UI 弹 "Work Socket was not connected"（PDA 原文） |
| socket write 抛异常 | `SendOutcome.WriteFailed(cause)` → UI 弹 "TCP send package failed: <cause>"（含 SSL 时 message 含 SSLException） |
| Auto=off 收到包 | `NacAutoResponder.respond` 返回 `Skipped` → `handleClient` 不写回，仅追加 log |
| Pack=off + sendHex 无效 hex | `Hex.decode` 抛 `IllegalArgumentException` → UI 弹 "Invalid hex" |

---

## 6. 测试策略（TDD）

每个改动**先写测试、再实现**。验收顺序：

1. `core/nac/NacAutoResponderTest.kt` 加 case：`autoEnabled=false` 时 `respond` 不调 matcher、不返回 reply。
2. `app/.../NacPageState BitNameFormatterTest.kt`（新文件）：`formatMessage(bits, profile, withFieldName=true)` 输出含 `t_iso8583.name`；false 时不含。
3. `core/transport/NacTcpServerTest.kt` 加 cases：
   - `sendToActiveClient` 在没有连接时返回 `NoActiveClient`
   - 在有连接后返回 `Sent`，client 端能 read 到加长度头的字节
   - SSL 路径同上
   - `closeActiveClient` 关闭当前 client，listen socket 仍可 accept 下一个
4. `app/.../NacServerControllerTest.kt`：
   - `sendNow` 委托到 server
   - `updateResponderConfig(autoEnabled=false)` 后 responder 不应答
5. UI 层：`NacPageStateTest.kt` 验证 `onSend` 走 Pack 与非 Pack 两条分支；`onConnectToggle` 调 `closeCurrentClient` 而非翻 boolean。

不写 Compose UI 渲染测试（成本高，本刀不要求）。手工 Smoke 测试：起一个 dev TCP client（netcat 或 Java 小脚本）连上 → Listen 端 Send 出去 → netcat 收到。

**覆盖率目标**：本刀新增代码 ≥ 80%（沿用项目既有目标）。

---

## 7. 验收标准

- 在 BMI profile 下 Listen 端口 3000 + Auto=off + Pack=on：
  - POS 端连上后 Client (1083) 显示 IP:Port
  - 用户编辑 Bit 列表 → 点 Send → POS 端收到正确 ISO8583 包（带 BCD 长度头）
  - 收到 POS 请求时不自动应答（Auto=off 验证通过）
- Auto=on：
  - 收到请求自动按 t_rsprule + t_bitdata 应答（既有功能保持）
- Pack=off + 用户填 hex：
  - 点 Send → 字节按用户填的 hex 直发（仅外层加长度头）
- BitName=on：
  - 1034/1035 中 Bit 行显示 `Bit 02 Pan = 6228...`
- 点 Close 按钮：
  - 当前 client 断开，端口 3000 仍在监听，新 client 可连入

---

## 8. 文件清单（预计变更）

```
core/transport/src/main/kotlin/cross/pda/transport/
  NacTcpServer.kt                      [改]
  SendOutcome.kt                       [新]
core/transport/src/test/kotlin/cross/pda/transport/
  NacTcpServerTest.kt                  [改：加 cases]

core/nac/src/main/kotlin/cross/pda/nac/
  NacAutoResponder.kt                  [改：加 autoEnabled lambda]
  NacResponderEvent.kt                 [改：加 Skipped variant，如果还没有]
core/nac/src/test/kotlin/cross/pda/nac/
  NacAutoResponderTest.kt              [改：加 case]

app/src/main/kotlin/cross/pda/app/nac/
  NacServerController.kt               [改：加 sendNow/closeCurrentClient/updateResponderConfig]
app/src/test/kotlin/cross/pda/app/nac/
  NacServerControllerTest.kt           [改：加 cases]

app/src/main/kotlin/cross/pda/app/ui/pages/
  NacPage.kt                           [改：onSend / onConnectToggle / Auto chip / BitName 接通]
  NacPageState.kt                      [改：formatMessage 加 withFieldName]
app/src/test/kotlin/cross/pda/app/ui/pages/
  NacPageStateTest.kt                  [改：新 case]
```

预估 ~10 个文件改动，~15-20 个新增/修改测试，可在一个工作 session 内完成。

---

## 9. 风险与回滚

- **风险 1**：JSSE `SSLSocket.write` 可能在握手未完成时抛 SSLHandshakeException。对策：`sendToActiveClient` 捕获并返回 `WriteFailed`，UI 显示原因。
- **风险 2**：多线程下 `activeClient` 切换 race（旧 client 退出、新 client 进来同时 Send）。对策：`AtomicReference` + per-client `writeLock`；`SendOutcome.NoActiveClient` 时 UI 提示重试。
- **风险 3**：`Auto=off` 切换为 `on` 后第一笔不立即生效。对策：`updateResponderConfig` 用 lambda 而非快照值（每次 `respond` 重新读）。
- **回滚**：每个文件改动独立提交（Conventional Commits），任何一个 commit revert 即可恢复对应组件；不会影响 ICC/EmvTLV/Mac 等其它 Tab。

---

## 10. 后续刀清单（不在本 spec）

- 第二刀：ARQC/ARPC 完整链 + Set AcKey 模态（P0）
- 第三刀：SaveLog 文件 IO（P1）
- 第四刀：Recv/Ascii + Recv/Hex + HexLLVar + Header 持久化（P1）
- 第五刀：Plugin SPI + Set Plugin 模态（P2）
- 第六刀：RS232 transport + Start 按钮（P2）

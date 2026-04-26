# Nac 发送域第一刀：复活死按钮 + 手工 Send 通到 socket — 实施计划

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让 Nac Tab 的手工 Send 按钮真正把 packed bytes 写到当前 connected client；让 `Send/Auto`、`Send/Pack`、`Send/BitName` 三个 toggle 真正生效；让 Close 按钮只断当前 client、不停 listen；Client 显示框 accept 后自动填 IP:Port。

**Architecture:** 在 `NacTcpServer` 维护单一 `activeClient` 引用 + 暴露 `sendToActiveClient` / `closeActiveClient` 公共 API；`NacAutoResponder` 接受 `autoEnabled` lambda 实现热切换；`NacServerController` 透传成 `sendNow` / `closeCurrentClient` / `updateResponderConfig`；UI 层把 `onSend` / `onConnectToggle` / Auto chip / BitName toggle 接通到 controller。

**Tech Stack:** Kotlin 21 + Compose Desktop · Kotest StringSpec + JUnit 5 · 真 SQLite + ephemeral TCP port · BouncyCastle for SSL test fixtures (沿用现有 `NacTcpServerTest`).

**Spec reference:** `docs/superpowers/specs/2026-04-26-nac-send-domain-revival-design.md`

---

## File Structure

新建 / 修改的文件按"自底向上"顺序：

| 层 | 文件 | 改动 |
|---|---|---|
| core/transport | `NacTcpServer.kt` | 改：加 `activeClient` `AtomicReference`、`sendToActiveClient`、`closeActiveClient` |
| core/transport | `SendOutcome.kt` | 新：sealed class（结果类型） |
| core/transport (test) | `NacTcpServerTest.kt` | 改：加 4 个 cases |
| core/nac | `NacAutoResponder.kt` | 改：构造加 `autoEnabled: () -> Boolean = { true }`；`respond` 顶部短路 |
| core/nac | `NacResponderEvent.kt` (即 NacAutoResponder.kt 内的 sealed class) | 改：加 `Skipped` variant |
| core/nac (test) | `NacAutoResponderTest.kt` | 改：加 1 case |
| app | `NacServerController.kt` | 改：加 `sendNow` / `closeCurrentClient` / `updateResponderConfig` / `Config.autoEnabled` 字段 |
| app (test) | `NacServerControllerTest.kt` | 改：加 3 cases |
| app | `NacPageState.kt` | 改：`formatMessage` 加 `withFieldName` 参数；公开新 overload |
| app (test) | `NacPageStateTest.kt` | 改：加 2 cases |
| app | `NacPage.kt` | 改：`onSend` 调 `sendNow`；`onConnectToggle` 调 `closeCurrentClient`；Auto chip 调 `updateResponderConfig`；BitName 传 formatter；Client 字段订阅事件 |

预计 11 文件修改 / 1 新建，~14 个新增测试。

---

## Build / Test Commands

- **单模块测试**：`./gradlew :core:transport:test --tests "*NacTcpServerTest*" -i`
- **全单元测试**：`./gradlew test`
- **App 单测**：`./gradlew :app:test --tests "*NacServerControllerTest*"`
- **顺序约定**：每个 task 末尾都有一次 `./gradlew :<module>:test`（不包整库）

---

## Chunk 1: core/transport · 让 server 能主动写当前 client

### Task 1.1: 引入 `SendOutcome` 类型

**Files:**
- Create: `core/transport/src/main/kotlin/cross/pda/transport/SendOutcome.kt`

- [ ] **Step 1: 写 outcome 类型**

```kotlin
package cross.pda.transport

/**
 * Result of [NacTcpServer.sendToActiveClient] — narrows the three
 * observable outcomes of pushing bytes to the connected POS terminal:
 *
 *  - [Sent]            bytes flushed to the underlying stream.
 *  - [NoActiveClient]  no peer is currently connected (the UI must
 *                      surface "Work Socket was not connected" — the
 *                      string PDA prints in the same scenario).
 *  - [WriteFailed]     the socket write threw; [cause] carries the
 *                      original IOException for the UI to render.
 *
 * Modelled as a sealed class so a `when` branch is exhaustive — adding
 * a new outcome later is a compile error at every call site.
 */
sealed class SendOutcome {
    data class Sent(val bytesWritten: Int) : SendOutcome()
    data object NoActiveClient : SendOutcome()
    data class WriteFailed(val cause: Throwable) : SendOutcome()
}
```

- [ ] **Step 2: 编译通过（无测试，只是类型）**

Run: `./gradlew :core:transport:compileKotlin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add core/transport/src/main/kotlin/cross/pda/transport/SendOutcome.kt
git commit -m "feat(transport): add SendOutcome result type"
```

---

### Task 1.2: 写 `sendToActiveClient` 测试（先 RED）

**Files:**
- Modify: `core/transport/src/test/kotlin/cross/pda/transport/NacTcpServerTest.kt`

- [ ] **Step 1: 在 NacTcpServerTest.kt 末尾加 4 个 cases**

把这 4 个 case 加到 `class NacTcpServerTest : StringSpec({` 大括号内（在最后一个 `}` 前）：

```kotlin
"sendToActiveClient with no peer returns NoActiveClient" {
    val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
    try {
        server.start()
        server.sendToActiveClient(byteArrayOf(0x30, 0x30)) shouldBe SendOutcome.NoActiveClient
    } finally {
        server.stop()
    }
}

"sendToActiveClient pushes bytes to the connected peer (BCD framed)" {
    val frameSpec = FrameSpec(LengthFormat.BCD)
    val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
    try {
        server.start()
        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
            sock.soTimeout = 2_000

            // Wait for the server to register the active client. We probe by
            // sending a no-op echo first so the worker thread has a chance to
            // register itself before we test the unsolicited push.
            val ping = FrameCodec.encode(byteArrayOf(0x39, 0x39), frameSpec)
            sock.getOutputStream().apply { write(ping); flush() }
            readOneFrame(sock, frameSpec) shouldBe byteArrayOf(0x39, 0x39)

            val pushed = byteArrayOf(0x30, 0x38, 0x31, 0x30, 0x01)
            val outcome = server.sendToActiveClient(pushed)
            outcome.shouldBeInstanceOf<SendOutcome.Sent>()
            (outcome as SendOutcome.Sent).bytesWritten shouldBeGreaterThan pushed.size

            readOneFrame(sock, frameSpec) shouldBe pushed
        }
    } finally {
        server.stop()
    }
}

"closeActiveClient drops the current peer but keeps listening" {
    val frameSpec = FrameSpec(LengthFormat.BCD)
    val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
    try {
        server.start()
        Socket().use { firstSock ->
            firstSock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
            firstSock.soTimeout = 2_000
            val ping = FrameCodec.encode(byteArrayOf(0x39), frameSpec)
            firstSock.getOutputStream().apply { write(ping); flush() }
            readOneFrame(sock = firstSock, spec = frameSpec) shouldBe byteArrayOf(0x39)

            server.closeActiveClient() shouldBe true

            // First socket should now see EOF on next read.
            val firstStream = DataInputStream(firstSock.getInputStream())
            val sentinel = firstStream.read()
            sentinel shouldBe -1
        }

        // The listen socket is still alive — a second connection should be
        // accepted and serviced.
        Socket().use { secondSock ->
            secondSock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
            secondSock.soTimeout = 2_000
            val ping = FrameCodec.encode(byteArrayOf(0x42), frameSpec)
            secondSock.getOutputStream().apply { write(ping); flush() }
            readOneFrame(secondSock, frameSpec) shouldBe byteArrayOf(0x42)
        }
    } finally {
        server.stop()
    }
}

"closeActiveClient with no peer returns false" {
    val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
    try {
        server.start()
        server.closeActiveClient() shouldBe false
    } finally {
        server.stop()
    }
}
```

需要在文件顶部 import：

```kotlin
import io.kotest.matchers.types.shouldBeInstanceOf
```

- [ ] **Step 2: 跑测试，确认 RED**

Run: `./gradlew :core:transport:test --tests "cross.pda.transport.NacTcpServerTest" -i`
Expected: 编译错误 — `Unresolved reference: sendToActiveClient` / `closeActiveClient` / `SendOutcome` (因为 NacTcpServer 还没实现)

- [ ] **Step 3: Commit 失败的测试（小步）**

```bash
git add core/transport/src/test/kotlin/cross/pda/transport/NacTcpServerTest.kt
git commit -m "test(transport): add sendToActiveClient + closeActiveClient cases (RED)"
```

---

### Task 1.3: 实现 `sendToActiveClient` 和 `closeActiveClient`

**Files:**
- Modify: `core/transport/src/main/kotlin/cross/pda/transport/NacTcpServer.kt`

- [ ] **Step 1: 在 NacTcpServer 内加 active client 跟踪 + 公共 API**

修改要点：

(a) 在 import 区添加：
```kotlin
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference
```

(b) 在 `private val activeSockets: MutableSet<Socket> = CopyOnWriteArraySet()` 这一行**下面**新增：
```kotlin
/**
 * The most recently accepted client. Updated by [handleClient] on
 * entry and cleared on exit. `null` while no peer is connected.
 *
 * Holds an [ActiveClient] that bundles the socket with its output
 * stream + a per-client write lock. The lock guarantees that an
 * unsolicited [sendToActiveClient] write cannot interleave with the
 * responder writing a normal reply on the worker thread.
 *
 * `AtomicReference` (vs `@Volatile var`) so swap-on-accept is a
 * single CAS rather than a guarded field — keeps the multi-client
 * race surface small without introducing a mutex on the hot path.
 */
private val activeClient = AtomicReference<ActiveClient?>(null)

private data class ActiveClient(
    val socket: Socket,
    val output: OutputStream,
    val writeLock: Any = Any(),
)
```

(c) 在 `handleClient` 方法**最顶部**（`try {` 内、`client.soTimeout` 行**之前**）插入：
```kotlin
val handle = ActiveClient(client, client.getOutputStream())
activeClient.set(handle)
```

把现有 `val output = client.getOutputStream()` 行改为：
```kotlin
val output = handle.output
```

把现有 `try { output.write(responseFrame); output.flush() }` 行改为（用 writeLock 保护，避免与 sendToActiveClient 交错）：
```kotlin
try {
    synchronized(handle.writeLock) {
        output.write(responseFrame)
        output.flush()
    }
} catch (_: IOException) {
    break
}
```

在 `finally` 块顶部新增（保证 client 退出时清掉 activeClient，并且只清掉自己，不踩别的 worker 的）：
```kotlin
activeClient.compareAndSet(handle, null)
```

(d) 在 class 末尾（在 `private companion object` **之前**）新增公共 API：
```kotlin
/**
 * Push [bytes] to the currently connected client, wrapping them in
 * the configured [FrameSpec] (length prefix + optional header).
 *
 * Returns:
 *  - [SendOutcome.NoActiveClient] when no peer is connected
 *  - [SendOutcome.Sent] with the wire-bytes count after a successful
 *    `write + flush`
 *  - [SendOutcome.WriteFailed] when the socket throws (network down,
 *    SSL handshake mid-flight, peer reset)
 *
 * Thread-safe: serialises against the per-client write lock so an
 * unsolicited push cannot interleave with the responder writing a
 * normal reply.
 *
 * Used by the UI's manual `Send` button (Dialog 134 control 1024).
 */
fun sendToActiveClient(bytes: ByteArray): SendOutcome {
    val handle = activeClient.get() ?: return SendOutcome.NoActiveClient
    val framed = FrameCodec.encode(bytes, config.frameSpec)
    return try {
        synchronized(handle.writeLock) {
            handle.output.write(framed)
            handle.output.flush()
        }
        SendOutcome.Sent(framed.size)
    } catch (t: IOException) {
        SendOutcome.WriteFailed(t)
    }
}

/**
 * Close the currently connected client, if any, leaving the listen
 * socket and accept loop intact. Mirrors PDA Close button (1020):
 * `0x42cf40` only kills the per-client socket, not the listener.
 *
 * Returns `true` when a peer was closed, `false` when no peer was
 * connected (UI uses this to decide whether to flash a status hint).
 */
fun closeActiveClient(): Boolean {
    val handle = activeClient.getAndSet(null) ?: return false
    try {
        handle.socket.close()
    } catch (_: IOException) {
        // best-effort
    }
    activeSockets.remove(handle.socket)
    return true
}
```

- [ ] **Step 2: 跑测试**

Run: `./gradlew :core:transport:test --tests "cross.pda.transport.NacTcpServerTest" -i`
Expected: 全部 cases 绿（含已有 cases 与新增 4 个）。

- [ ] **Step 3: 如果有失败，调试**

常见问题：
- `sendToActiveClient pushes bytes...` 失败：检查 `handleClient` 是否在 `client.getOutputStream()` 之前 set `activeClient`；测试里 ping 后 `activeClient` 应该已设置。
- `closeActiveClient drops the current peer` 失败：检查 `socket.close()` 是否真的让 firstSock 收到 EOF — 可能需要 sleep 50ms 让 OS 完成 RST。如果偶尔 flaky，加 `Thread.sleep(50)` 或改用 `eventually(2.seconds) { ... }` (Kotest 内置).

- [ ] **Step 4: Commit**

```bash
git add core/transport/src/main/kotlin/cross/pda/transport/NacTcpServer.kt
git commit -m "feat(transport): add sendToActiveClient + closeActiveClient APIs"
```

---

## Chunk 2: core/nac · 让 responder 支持 Auto 热开关

### Task 2.1: 加 `Skipped` event variant

**Files:**
- Modify: `core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt`

- [ ] **Step 1: 在 `sealed class NacResponderEvent` 内加 variant**

在 `data class Error(val cause: NacResponderException) : NacResponderEvent()` **下面**加：

```kotlin
/**
 * Emitted when the responder is short-circuited because the user has
 * Auto disabled. The transport layer treats this like [NoMatch]:
 * no reply is written and the connection stays open. Lets the UI
 * surface "request received but Auto is off" without showing a red
 * error.
 */
data class Skipped(val request: ByteArray, val reason: SkipReason) : NacResponderEvent() {
    enum class SkipReason { AUTO_DISABLED }

    override fun equals(other: Any?): Boolean = this === other ||
        (other is Skipped && reason == other.reason && request.contentEquals(other.request))

    override fun hashCode(): Int = 31 * reason.hashCode() + request.contentHashCode()
}
```

- [ ] **Step 2: 编译验证**

Run: `./gradlew :core:nac:compileKotlin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt
git commit -m "feat(nac): add NacResponderEvent.Skipped variant"
```

---

### Task 2.2: 测试 `autoEnabled=false` 短路（先 RED）

**Files:**
- Modify: `core/nac/src/test/kotlin/cross/pda/nac/NacAutoResponderTest.kt`

- [ ] **Step 1: 在 NacAutoResponderTest.kt 末尾大括号内加 1 case**

```kotlin
"autoEnabled=false short-circuits before matcher and emits Skipped" {
    val db = freshDatabase()
    seed(db)
    val events = mutableListOf<NacResponderEvent>()
    val responder = NacAutoResponder(
        paramId = PARAM,
        fieldDao = Iso8583FieldDao(db),
        rspRuleDao = RspRuleDao(db),
        bitDataDao = BitDataDao(db),
        macProvider = MacProvider { _ -> ByteArray(0) },
        onEvent = { events.add(it) },
        autoEnabled = { false },                  // <-- 关键
    )
    val request = wireFor0100(/* sample digit body */)

    val ex = shouldThrow<AutoDisabledException> { responder.respond(request) }
    ex.mti shouldBe MTI_REQ

    events.shouldHaveSize(2)
    events[0].shouldBeInstanceOf<NacResponderEvent.Request>()
    events[1].shouldBeInstanceOf<NacResponderEvent.Skipped>()
    (events[1] as NacResponderEvent.Skipped).reason shouldBe
        NacResponderEvent.Skipped.SkipReason.AUTO_DISABLED
}
```

> 注意：测试假定有一个 `freshDatabase()` 与 `wireFor0100(...)` helper —— 在文件顶部已经存在的 helper（如果没有，沿用文件中已有的内联构造方式，把 case 写得 self-contained 即可）。如果现有 `NacAutoResponderTest` 用 `seed(db)` 后 inline 构造 0100 请求，把 `wireFor0100` 替换成那段 inline 构造即可。

- [ ] **Step 2: 跑测试，确认 RED**

Run: `./gradlew :core:nac:test --tests "cross.pda.nac.NacAutoResponderTest" -i`
Expected: 编译错误 `Unresolved reference: autoEnabled` / `AutoDisabledException`

- [ ] **Step 3: Commit RED**

```bash
git add core/nac/src/test/kotlin/cross/pda/nac/NacAutoResponderTest.kt
git commit -m "test(nac): autoEnabled=false short-circuit case (RED)"
```

---

### Task 2.3: 实现 `autoEnabled` lambda + `AutoDisabledException`

**Files:**
- Modify: `core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt`

- [ ] **Step 1: 给构造函数加 `autoEnabled` 参数**

把现有构造函数签名改为：

```kotlin
class NacAutoResponder(
    private val paramId: Int,
    private val fieldDao: Iso8583FieldDao,
    rspRuleDao: RspRuleDao,
    private val bitDataDao: BitDataDao,
    private val macProvider: MacProvider,
    private val onEvent: (NacResponderEvent) -> Unit = {},
    private val delaySeconds: Int = 0,
    private val sleeper: (Long) -> Unit = Thread::sleep,
    /**
     * Returns whether Auto is currently enabled. Read on **every**
     * `respond` call — the lambda lets the UI flip Auto without
     * tearing down and rebuilding the responder. Defaults to always-on
     * to preserve the pre-feature behaviour and keep test wiring small.
     */
    private val autoEnabled: () -> Boolean = { true },
) : NacResponder {
```

- [ ] **Step 2: `respond` 顶部加短路**

把 `respond` 函数体顶部（在 `emit(NacResponderEvent.Request(request))` **之后**）加：

```kotlin
if (!autoEnabled()) {
    emit(NacResponderEvent.Skipped(request, NacResponderEvent.Skipped.SkipReason.AUTO_DISABLED))
    throw AutoDisabledException(extractMtiHint(request))
}
```

在 `class NacAutoResponder` **同文件末尾**（紧邻 `NoMatchException` 之后）加：

```kotlin
/**
 * Thrown by [NacAutoResponder.respond] when `autoEnabled()` returns
 * false. The transport layer catches it the same way as
 * [NoMatchException]: no reply is written, the connection is left
 * open (or closed when `oneTxn = true`). Carries an MTI hint so the
 * UI can show "Auto off — ignored 0100" without re-parsing.
 */
class AutoDisabledException(val mti: String) :
    NacResponderException("Auto disabled, ignored MTI=$mti")
```

在文件末尾（NacAutoResponder class 内 `private companion object` **之前**）添加 helper：

```kotlin
/**
 * Best-effort MTI extractor for the Skipped event hint. We avoid
 * running the full Iso8583Unpacker here — Auto-off should be near-zero
 * cost and we don't want to throw on garbage frames before the user
 * even sees the request. Returns "?" when the bytes are too short or
 * the MTI nibbles aren't valid BCD.
 */
private fun extractMtiHint(bytes: ByteArray): String {
    if (bytes.size < 2) return "?"
    fun nibblesValid(b: Byte): Boolean {
        val hi = (b.toInt() ushr 4) and 0x0F
        val lo = b.toInt() and 0x0F
        return hi <= 9 && lo <= 9
    }
    if (!nibblesValid(bytes[0]) || !nibblesValid(bytes[1])) return "?"
    return "%02X%02X".format(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF)
}
```

- [ ] **Step 3: 更新 transport 层 catch — `NacTcpServer.handleClient` 已经 catch `NoMatchException` 走 silent drop，但 `AutoDisabledException` 是 `NoMatchException` 的兄弟，需要类似处理**

修改 `core/transport/src/main/kotlin/cross/pda/transport/NacTcpServer.kt` 的 `handleClient` 方法：

把现有这段：
```kotlin
} catch (_: NoMatchException) {
    // No rule matched: PDA logs "No response rule defined,
    // skipping process." (reports/16 §8 / reports/12 §5.1)
    // and keeps the connection open for the next request.
    // We do *not* write back and we do *not* close — the UI
    // sees a NoMatch event via NacAutoResponder; the wire
    // peer simply waits or sends another request.
    if (config.oneTxn) break else continue
}
```

改成（同样的语义对 `AutoDisabledException` 适用）：
```kotlin
} catch (_: NoMatchException) {
    // No rule matched: PDA logs "No response rule defined,
    // skipping process." (reports/16 §8 / reports/12 §5.1)
    // and keeps the connection open for the next request.
    if (config.oneTxn) break else continue
} catch (_: AutoDisabledException) {
    // User has Auto off — drop request silently, mirror the
    // NoMatch path (UI gets a NacResponderEvent.Skipped event).
    if (config.oneTxn) break else continue
}
```

并在 imports 里加（与 NoMatchException 同源）：
```kotlin
import cross.pda.nac.AutoDisabledException
```

- [ ] **Step 4: 跑两个模块的测试**

Run: `./gradlew :core:nac:test :core:transport:test -i`
Expected: 全绿（含新加的 autoEnabled 短路 case + 既有 cases）。

- [ ] **Step 5: Commit**

```bash
git add core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt \
        core/transport/src/main/kotlin/cross/pda/transport/NacTcpServer.kt
git commit -m "feat(nac): add autoEnabled lambda + AutoDisabledException short-circuit"
```

---

## Chunk 3: app · controller 透传 sendNow / closeCurrentClient / Auto 热切换

### Task 3.1: 测试 controller 新 API（先 RED）

**Files:**
- Modify: `app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt`

- [ ] **Step 1: 在 NacServerControllerTest.kt 大括号内末尾加 3 cases**

```kotlin
"sendNow with no active client returns NoActiveClient" {
    withController { controller, _ ->
        controller.start(defaultConfig())
        controller.sendNow(byteArrayOf(0x30, 0x30)) shouldBe SendOutcome.NoActiveClient
    }
}

"sendNow pushes packed bytes to the connected client" {
    withController { controller, db ->
        seed(db)
        controller.start(defaultConfig().copy(paramId = PARAM))
        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
            sock.soTimeout = 2_000

            // First send a 0100 → server replies 0110 → activeClient is now bound.
            val req0100 = wirePayload0100(/* digits */)
            val frame = FrameCodec.encode(req0100, frameSpec)
            sock.getOutputStream().apply { write(frame); flush() }
            readFramedPayload(sock, frameSpec)   // discard auto reply

            // Manual push: server should deliver these bytes (length-prefixed).
            val pushed = byteArrayOf(0x30, 0x38, 0x30, 0x30, 0x77, 0x88)
            controller.sendNow(pushed).shouldBeInstanceOf<SendOutcome.Sent>()
            readFramedPayload(sock, frameSpec) shouldBe pushed
        }
    }
}

"closeCurrentClient drops the peer but leaves listener bound" {
    withController { controller, _ ->
        controller.start(defaultConfig())
        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
            sock.soTimeout = 2_000

            // Provoke registration as activeClient via a no-op echo handled by
            // the default responder (assert that a responder write happened).
            val ping = FrameCodec.encode(byteArrayOf(0x39), frameSpec)
            sock.getOutputStream().apply { write(ping); flush() }
            // Reading is not strictly necessary — we just want activeClient set.
            try { sock.getInputStream().read() } catch (_: Throwable) { /* ignore */ }

            controller.closeCurrentClient() shouldBe true
        }

        // Listener still alive — second connect succeeds.
        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
            // If we get here without IOException, the listener is alive.
        }
    }
}

"updateResponderConfig(autoEnabled=false) silences subsequent replies" {
    withController { controller, db ->
        seed(db)
        val replies = mutableListOf<NacResponderEvent>()
        val unsubscribe = controller.subscribe { replies.add(it) }
        try {
            controller.start(defaultConfig().copy(paramId = PARAM))
            controller.updateResponderConfig(autoEnabled = false)

            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", controller.boundPort()), 2_000)
                sock.soTimeout = 1_000
                val frame = FrameCodec.encode(wirePayload0100(/* digits */), frameSpec)
                sock.getOutputStream().apply { write(frame); flush() }

                // No reply expected within soTimeout.
                shouldThrow<IOException> { readFramedPayload(sock, frameSpec) }
            }
        } finally {
            unsubscribe()
        }

        replies.any { it is NacResponderEvent.Skipped } shouldBe true
    }
}
```

如果 `withController` / `defaultConfig` / `wirePayload0100` / `readFramedPayload` 这些 helper 不存在，照搬现有测试中已经使用的等价写法（同文件已有 `seed(db)`、`Iso8583Packer.pack(...)` 等模式）。**首选**：模仿文件中已有的"start → connect → read → stop"片段把 helper inline 在 case 内。

新 imports：
```kotlin
import cross.pda.transport.SendOutcome
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.IOException
```

- [ ] **Step 2: 跑测试，确认 RED**

Run: `./gradlew :app:test --tests "cross.pda.app.nac.NacServerControllerTest" -i`
Expected: 编译错误 `Unresolved reference: sendNow / closeCurrentClient / updateResponderConfig`

- [ ] **Step 3: Commit RED**

```bash
git add app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt
git commit -m "test(app): controller sendNow/closeCurrentClient/updateResponderConfig (RED)"
```

---

### Task 3.2: 实现 controller 新 API

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt`

- [ ] **Step 1: `Config` 数据类加 `autoEnabled` 字段**

把 `Config` 的最后一个字段后面加：
```kotlin
/**
 * Whether Auto-response is currently enabled. Mirrors the Send pane's
 * `Auto` checkbox (Dialog 134 control 1040). Held as a snapshot at
 * [start] time and as a live `@Volatile` after that — see
 * [updateResponderConfig].
 */
val autoEnabled: Boolean = true,
```

- [ ] **Step 2: 给 controller 加运行时 Auto 状态字段**

在 `private val subscribers = ...` 行下面加：
```kotlin
/**
 * Live Auto switch. Read by the [NacAutoResponder] lambda on every
 * incoming request, so flipping this field via [updateResponderConfig]
 * takes effect on the very next packet without restarting the server.
 */
@Volatile
private var autoEnabled: Boolean = true
```

- [ ] **Step 3: `start` 内把 `autoEnabled` 透传给 responder**

把现有 `val responder = NacAutoResponder(...)` 调用改成：
```kotlin
autoEnabled = config.autoEnabled
val responder = NacAutoResponder(
    paramId = config.paramId,
    fieldDao = services.iso8583FieldDao,
    rspRuleDao = services.rspRuleDao,
    bitDataDao = services.bitDataDao,
    macProvider = CryptoMacProvider(),
    onEvent = { event -> dispatch(event) },
    delaySeconds = config.responseDelaySeconds,
    autoEnabled = { this.autoEnabled },   // <-- lambda 读 controller 字段
)
```

- [ ] **Step 4: 加 `sendNow` / `closeCurrentClient` / `updateResponderConfig` 方法**

在 `dispatch` 方法之前加：
```kotlin
/**
 * Push [bytes] to the currently connected client. Returns
 * [SendOutcome.NoActiveClient] when the controller is stopped or
 * no peer has connected. Forwards to [NacTcpServer.sendToActiveClient].
 *
 * Wire format follows [Config.frameSpec] — same length prefix the
 * Listen path uses for replies.
 */
fun sendNow(bytes: ByteArray): SendOutcome =
    server?.sendToActiveClient(bytes) ?: SendOutcome.NoActiveClient

/**
 * Drop the currently connected peer; the listen socket stays bound
 * and the next POS connection is accepted normally. Mirrors PDA
 * Close button (Dialog 134 control 1020). Returns `true` when a peer
 * was actually closed, `false` when none was connected.
 */
fun closeCurrentClient(): Boolean = server?.closeActiveClient() ?: false

/**
 * Flip the Auto switch without restarting the server. Affects the
 * next request — the responder lambda reads the field on each
 * `respond` call.
 *
 * The UI calls this when the user toggles the `Auto` chip while a
 * Listen session is already running.
 */
fun updateResponderConfig(autoEnabled: Boolean) {
    this.autoEnabled = autoEnabled
}
```

需要 import:
```kotlin
import cross.pda.transport.SendOutcome
```

- [ ] **Step 5: 跑测试**

Run: `./gradlew :app:test --tests "cross.pda.app.nac.NacServerControllerTest" -i`
Expected: 全绿。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt
git commit -m "feat(app): controller sendNow + closeCurrentClient + updateResponderConfig"
```

---

## Chunk 4: app · UI 层接通 Auto / Pack / BitName / Send / Close / Client

### Task 4.1: `NacPageState.formatMessage` 加 `withFieldName` 参数（先 RED）

**Files:**
- Modify: `app/src/test/kotlin/cross/pda/app/ui/pages/NacPageStateTest.kt`

- [ ] **Step 1: 在测试文件大括号内末尾加 2 cases**

```kotlin
"parseRecv with withFieldName=true emits Bit nn FieldName = value" {
    val parsed = NacPageState.parseRecv(
        hex = sampleHex0810,
        specs = sampleSpecs,
        bitNames = mapOf(3 to "ProcCode", 12 to "LocalTime"),
    ).getOrThrow()

    parsed shouldContain "Bit 3 ProcCode = "
    parsed shouldContain "Bit 12 LocalTime = "
}

"parseRecv with empty bitNames falls back to Bit nn = value (back-compat)" {
    val parsed = NacPageState.parseRecv(
        hex = sampleHex0810,
        specs = sampleSpecs,
    ).getOrThrow()

    parsed shouldContain "Bit 3 = "
    parsed shouldNotContain "ProcCode"
}
```

需要确保测试文件顶部有合适的 `sampleHex0810` / `sampleSpecs` 常量（沿用文件中已有的 sample）。如果没有，从 `NacPageStateTest` 中复制现有 round-trip 测试用到的 fixture 到顶层 `companion object` 里。

新 import:
```kotlin
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
```

- [ ] **Step 2: 跑测试，确认 RED**

Run: `./gradlew :app:test --tests "cross.pda.app.ui.pages.NacPageStateTest" -i`
Expected: 编译错误 `parseRecv` 不接受 `bitNames` 参数。

- [ ] **Step 3: Commit RED**

```bash
git add app/src/test/kotlin/cross/pda/app/ui/pages/NacPageStateTest.kt
git commit -m "test(app): NacPageState.parseRecv withFieldName cases (RED)"
```

---

### Task 4.2: 实现 `withFieldName` / `bitNames` 参数

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPageState.kt`

- [ ] **Step 1: `parseRecv` 加可选 `bitNames` 参数**

把现有 `parseRecv` 签名改为：
```kotlin
fun parseRecv(
    hex: String,
    specs: Map<Int, BitSpec>,
    mtiEncoding: Encoding = Encoding.BCD,
    headerHex: String = "",
    autoStripTpdu: Boolean = true,
    /**
     * Optional bit-id → field-name map (sourced from `t_iso8583.name`).
     * When non-empty, the rendered dump uses
     * `Bit nn FieldName = value` for any bit present in this map and
     * falls back to `Bit nn = value` for bits without a name. Empty
     * map keeps the old `Bit nn = value` output for back-compat.
     */
    bitNames: Map<Int, String> = emptyMap(),
): Result<String> = runCatching {
    val bytes = stripHeader(parseHex(hex), headerHex, autoStripTpdu)
    val message = Iso8583Unpacker.unpack(bytes, specs, mtiEncoding = mtiEncoding)
    formatMessage(message, specs, bitNames)
}
```

- [ ] **Step 2: `formatMessage` 加 `bitNames` 参数**

```kotlin
private fun formatMessage(
    message: Iso8583Message,
    specs: Map<Int, BitSpec>,
    bitNames: Map<Int, String> = emptyMap(),
): String {
    val out = StringBuilder()
    out.append("Message = ").append(message.mti)

    val bits = message.fields.keys.toSortedSet()
    val bitmapBytes = Bitmap(bits).encode()
    out.append('\n').append("Bitmap = ")
    bitmapBytes.joinTo(out, separator = " ") { "%02X".format(it.toInt() and 0xFF) }

    for (bit in bits) {
        val spec = specs[bit]
            ?: throw IllegalArgumentException("bit $bit: no BitSpec defined")
        val display = naturalToDisplay(bit, message.fields.getValue(bit), spec)
        out.append('\n').append("Bit ").append(bit)
        bitNames[bit]?.takeIf { it.isNotBlank() }?.let { out.append(' ').append(it) }
        out.append(" = ").append(display)
    }
    return out.toString()
}
```

- [ ] **Step 3: 跑测试**

Run: `./gradlew :app:test --tests "cross.pda.app.ui.pages.NacPageStateTest" -i`
Expected: 全绿，含原有 round-trip cases（`packSend(parseRecv(x)) == x` 仍成立 — `bitNames=emptyMap()` 时输出格式与之前一致）。

- [ ] **Step 4: Commit**

```bash
git add app/src/main/kotlin/cross/pda/app/ui/pages/NacPageState.kt
git commit -m "feat(app): NacPageState.parseRecv accepts bitNames map for BitName toggle"
```

---

### Task 4.3: `NacPage.kt` 接通 onSend → controller.sendNow

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

- [ ] **Step 1: 修改 `onSend` lambda**

定位到现有 `onSend = { ... }` 处（文件中约 L378-394 的 `NacPage.kt:378`）。

把它替换成：
```kotlin
onSend = {
    val packed: ByteArray? = if (sendPack) {
        // Pack=on: structured Bit list -> ISO8583 bytes
        val packResult = NacPageState.packSend(sendStructured, parserSpecs)
        packResult.fold(
            onSuccess = { hex ->
                packedHex = hex
                runCatching { Hex.decode(hex) }.getOrNull()
            },
            onFailure = { t ->
                lastListenError = "Pack failed: ${t.message}"
                onLog(LogLevel.ERROR, "Nac Send pack failed: ${t.message}")
                null
            },
        )
    } else {
        // Pack=off: hex raw -> bytes (no ISO8583)
        runCatching { Hex.decode(sendHex.replace(Regex("\\s+"), "")) }
            .onFailure { t ->
                lastListenError = "Invalid hex: ${t.message}"
                onLog(LogLevel.ERROR, "Nac Send raw hex parse failed: ${t.message}")
            }
            .getOrNull()
    } ?: return@onSend

    when (val outcome = nacController.sendNow(packed)) {
        is SendOutcome.Sent -> {
            onLog(LogLevel.INFO, "Nac Send → ${packed.size}B (wire ${outcome.bytesWritten}B)")
            lastListenError = null
        }
        SendOutcome.NoActiveClient -> {
            lastListenError = "Work Socket was not connected"
            onLog(LogLevel.WARN, "Nac Send: no active client")
        }
        is SendOutcome.WriteFailed -> {
            lastListenError = "TCP send package failed: ${outcome.cause.message}"
            onLog(LogLevel.ERROR, "Nac Send write failed: ${outcome.cause.message}")
        }
    }
},
```

新增 import：
```kotlin
import cross.pda.transport.SendOutcome
import cross.pda.codec.Hex
```

注意 — `sendStructured`、`sendHex`、`packedHex` 这几个状态名沿用文件中现有的命名（如果项目用了不同名字，照搬即可）。同时 `onLog` 与 `LogLevel` 已经在文件里 import。

如果文件中 `NacPageState.parseRecv` 的调用没有 wire `bitNames`，**同时**修改：找到现有 `parseRecv(...)` 调用，把第六个参数 `bitNames = nameMap` 加上，其中 `nameMap` 这样构建：
```kotlin
val nameMap: Map<Int, String> = if (sendBitName) {
    parserSpecs.keys.mapNotNull { bit ->
        // BitName 来自 Iso8583FieldDao.loadProfile 的 fields 映射 — 当前页
        // 已经持有 parserSpecs，但 spec 不带 name。改为从 services
        // 取一份带 name 的 profile：
        services.iso8583FieldDao
            .loadProfile(activeProfileId)
            .let { p -> p.fields[bit]?.let { /* spec 没有 name */ null } }
    }.let { /* 略 */ emptyMap() }
} else emptyMap()
```

> **重要简化**：`Iso8583FieldProfile` / `BitSpec` 当前不一定带 `name`（spec 来自 `t_iso8583` 但 ORM 映射可能丢了 name）。**先验证一下**：
> ```bash
> grep -n "name" core/storage/src/main/kotlin/cross/pda/storage/Iso8583FieldProfile.kt
> ```
> - 如果 `Iso8583FieldProfile` 已经带 `bitNames: Map<Int, String>` 字段，直接用。
> - 如果没有，先开一个支线 task：在 `Iso8583FieldDao.loadProfile` 内加载 `t_iso8583.name` 字段并暴露成 `Map<Int, String>`，**这是 BitName 工作的硬前置**。本计划在 Task 4.5 处理。

- [ ] **Step 2: 跑测试**

Run: `./gradlew :app:test`
Expected: 全绿（既有测试不变，nac 相关测试通过）。

- [ ] **Step 3: Commit**

```bash
git add app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt
git commit -m "feat(app): wire NacPage onSend to controller.sendNow with Pack/raw branches"
```

---

### Task 4.4: `NacPage.kt` 接通 onConnectToggle → closeCurrentClient + Auto → updateResponderConfig

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

- [ ] **Step 1: 改 `onConnectToggle`**

定位到 `onConnectToggle = { connected = !connected }`（文件中约 L513）。

替换成：
```kotlin
onConnectToggle = {
    if (connected) {
        if (nacController.closeCurrentClient()) {
            connected = false
            onLog(LogLevel.INFO, "Nac client closed (listener still bound)")
        } else {
            onLog(LogLevel.WARN, "Nac Close: no active client")
        }
    } else {
        // 没有 "主动 connect" 路径 — host simulator 是被动 accept 模型。
        onLog(LogLevel.WARN, "Nac Connect: passive mode — wait for POS to connect")
    }
},
```

并把 `connected` 状态从用户切的 boolean 改成由 controller 事件驱动的派生值 — 最小改动：在 `LaunchedEffect` 或 `nacController.subscribe` 处订阅事件，遇到 `Request` 的第一笔 → `connected = true`，遇到无 client 的 close 触发后 → `connected = false`。但这个 callback 现在在异步线程，需要 `withContext(Dispatchers.Main)` 或类似。

> **简化策略**：本刀**只做** Close 按钮的语义修复，`connected` 自动派生留给后续刀。`connected` 仍是手动 toggle 的 boolean，但 Close 路径把它设为 false，Listen 启动后用户再点 Connect 显示 toggle 也无副作用。

- [ ] **Step 2: 改 Auto chip 的 onAutoToggle**

定位到 `auto = sendAuto, onAutoToggle = { sendAuto = !sendAuto }`（文件中约 L363）。

替换成：
```kotlin
auto = sendAuto,
onAutoToggle = {
    sendAuto = !sendAuto
    if (nacController.isRunning) {
        nacController.updateResponderConfig(autoEnabled = sendAuto)
    }
    onLog(LogLevel.INFO, "Nac Auto = $sendAuto")
},
```

- [ ] **Step 3: Listen 启动时把当前 sendAuto 传给 Config**

定位到 `nacController.start(NacServerController.Config(...))`（文件中约 L478-510）。在 `Config(...)` 构造里加：
```kotlin
autoEnabled = sendAuto,
```

- [ ] **Step 4: Client (1083) 显示框接订阅事件**

在 `nacController.subscribe { event -> ... }` 处（文件中约 L240-260），加对 `Request` 事件的处理 — 第一笔请求来时把 `client` 字段设为 "peer" 字符串。但事件本身不带 peer 信息（NacResponderEvent 只有 bytes / message / match），需要扩展。

> **简化策略**：本刀**不做** Client 字段自动填充，留给后续刀（需要扩展事件类型携带 peer endpoint）。本 task 只把 `connected` 驱动改一下：
>
> 在 `nacController.subscribe` 里加：
> ```kotlin
> when (event) {
>     is NacResponderEvent.Request -> connected = true
>     // 其它事件不动 connected
>     else -> {}
> }
> ```

这样用户看到 Listen 启动后 `connected=false`，第一笔 POS 请求来时 chip 自动变绿，点 Close 后变灰。

- [ ] **Step 5: 跑全部 app 测试**

Run: `./gradlew :app:test -i`
Expected: 全绿。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt
git commit -m "feat(app): NacPage Close→closeCurrentClient, Auto chip→hot updateResponderConfig"
```

---

### Task 4.5: BitName 接通到 formatter

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

**Fact-checked**：`BitSpec.name` 已存在 (`core/iso8583/.../BitSpec.kt:80`，默认 `""`)；`Iso8583FieldDao.loadProfile` 已从 `t_iso8583.name` 列读入 (`core/storage/.../Iso8583FieldDao.kt:43`)。所以**不需要**扩 `Iso8583FieldProfile` —— 直接从 `parserSpecs[bit]?.name` 取。

- [ ] **Step 1: 在所有 `NacPageState.parseRecv(...)` 调用处加 `bitNames` 参数**

定位现有调用（约 L222、L234、L297、L382 — 用 `grep -n "parseRecv" app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt` 复核）。

在每个调用处的最末尾加：
```kotlin
bitNames = if (sendBitName)
    parserSpecs.mapValues { it.value.name }.filterValues { it.isNotBlank() }
else emptyMap(),
```

如果某些调用点不在 `sendBitName` scope 内（例如 worker 线程回调），就把 `bitNames` 算成一个 `derivedStateOf` / `remember(parserSpecs, sendBitName)` 的 val 抽到 composable 顶层：
```kotlin
val bitNames: Map<Int, String> = remember(parserSpecs, sendBitName) {
    if (sendBitName)
        parserSpecs.mapValues { it.value.name }.filterValues { it.isNotBlank() }
    else emptyMap()
}
```

然后所有 `parseRecv(...)` 处都用这个 val。

- [ ] **Step 2: 跑全部 nac 相关测试**

Run: `./gradlew :app:test --tests "cross.pda.app.ui.pages.NacPageStateTest" :app:test --tests "cross.pda.app.nac.NacServerControllerTest" -i`
Expected: 全绿（既有 round-trip 测试不变 — `bitNames=emptyMap()` 时输出格式与之前一致；新增 BitName 测试通过）。

- [ ] **Step 3: Commit**

```bash
git add app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt
git commit -m "feat(app): wire BitName toggle to NacPageState.parseRecv via BitSpec.name"
```

---

## Chunk 5: 全栈验证 + 手工 smoke

### Task 5.1: 全库测试 + 编译检查

- [ ] **Step 1: 跑全部模块测试**

Run: `./gradlew test`
Expected: BUILD SUCCESSFUL；不应有任何测试 fail / skip。

- [ ] **Step 2: 跑 ktlint / detekt（如有）**

```bash
./gradlew check 2>&1 | tail -30
```

如有 lint warning 修复后重跑。

- [ ] **Step 3: 启动 app 冒烟（可选，需手工）**

```bash
./gradlew :app:run
```

操作清单：
1. 切到 Nac Tab。
2. Port=3000，点 Listen → 期待 chip "Stop · Listening"。
3. 用 netcat 模拟 POS：`(printf '\x00\x07\x60\x00\x00\x00\x01'; sleep 1) | nc 127.0.0.1 3000` — 期待 server 返回 frame；UI 看到 Connected。
4. Auto 取消勾 → 再用 netcat 发包 → server 不回；UI log "Skipped"。
5. 编辑 Send 区 Bit list → 点 Send → netcat 端收到。
6. 点 Close → netcat 端 EOF；端口 3000 仍在监听；新 nc 可连。

记录任何 UX 反馈到 follow-up issue。

---

### Task 5.2: 准备 PR / 自评清单

- [ ] **Step 1: 写一份 commit summary**

```bash
git log --oneline 22ec384..HEAD
```

(应有 7-8 个 commits — spec、SendOutcome、NacTcpServer test+impl、Skipped event、Auto test+impl、Controller test+impl、NacPageState、NacPage 接通、BitName)

- [ ] **Step 2: 自评清单（spec §7 验收标准重抄）**

```text
[ ] BMI / Listen 3000 / Auto=off / Pack=on：POS 连上，Send 编辑 Bit 列表点 Send → POS 收到正确 ISO8583 包
[ ] Auto=off 时收到包不自动应答（NacResponderEvent.Skipped）
[ ] Auto=on 时既有自动应答路径不退化
[ ] Pack=off + 用户填 raw hex → 直发（仅外层加长度头）
[ ] BitName=on 时 Bit 行带字段名
[ ] Close 按钮断当前 client，端口仍在监听，新 client 可连
[ ] 全部既有测试通过
[ ] 新增至少 9 个测试（4 transport + 1 nac + 3 controller + 2 NacPageState）
```

- [ ] **Step 3: 决定是否新建 branch + 推送**

按用户偏好（这次没指明），先**不**推 origin。等用户指示。

---

## Risk Register

| # | 风险 | 触发场景 | 缓解 |
|---|---|---|---|
| 1 | `sendToActiveClient` race：旧 client 退出 + 新 client 进来同时调用 | UI Send 与 worker handleClient cleanup 并发 | `AtomicReference` + per-client `writeLock`；返回 `NoActiveClient` 时 UI 提示重试 |
| 2 | JSSE `SSLSocket.write` 在握手未完成抛异常 | SSL 模式下用户手快 | catch IOException → `WriteFailed`，UI 显示原因 |
| 3 | `closeActiveClient` 关 SSL 连接发 close_notify alert | 与原 PDA 裸 RST 行为不一致 | 已知差异，记入 §10 follow-up；本刀不修 |
| 4 | `Iso8583FieldProfile` 不带 `bitNames` | BitName 接通需要先扩字段 | Task 4.5 分支 B 处理 |
| 5 | `connected` 状态由用户翻 boolean → 改为事件驱动 | 用户切换可能短暂不一致 | 仅在第一笔 Request 时设 true，Close 时设 false；本刀接受 |

---

## Out of Scope（重申，下一刀）

- ARQC / ARPC 校验链 + Set AcKey 模态 + AcKey DAO（P0）
- SaveLog 文件 IO（P1）
- Recv/Ascii + Recv/Hex + HexLLVar UI（P1）
- BcdLength / AsciiLength / NoLength / InfoHeader 持久化到 t_paramitem（P1）
- Plugin SPI / Set Plugin 模态（P2）
- RS232 整链（P2）
- Set Factor 模态 + DefArqcFactor DAO（P0 但需 ARQC 链先行）
- `criteria` 编码与 BMI 对齐（P1，独立修复）
- `BitDataType.code 8` 语义 INCREASE vs MTI Gen 复核（P1）

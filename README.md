# PDA Cross

PDA Cross 是 PDA（POS Development Assistant）的 macOS 桌面重写版，使用 Kotlin/JVM 与 Compose Multiplatform Desktop 构建。项目面向支付终端与 POS 联调场景，提供报文编解码、加密/MAC、NAC 主机模拟、代理转发、Socket 调试、串口监控、ICC/EMV 辅助解析等工具能力。

## 功能

- `Des`：DES、3DES、AES、SM4、RSA、SM2/SM3 等密码学工具入口。
- `Mac`：CBC MAC、Retail MAC、CUP MAC、Fast MAC、XOR MAC 等 MAC 计算。
- `Xor`：异或、LRC、哈希、编码转换等基础数据处理。
- `Nac`：ISO8583/NAC 报文收发、字段解析、自动应答、响应规则、ARQC/ARPC 处理、TCP/SSL/RS232 传输。
- `Proxy`：本地监听并转发上下游连接，用于联调中间链路。
- `Socket`：TCP/UDP 客户端与服务端调试。
- `Bitmap`：ISO8583 bitmap 与字段结构辅助解析。
- `Icc`：ICC 日志、SW1/SW2 状态码与 APDU 辅助信息。
- `SerMon`：串口监控与收发调试。
- `EmvTLV`：EMV TLV 解析、标签字典查询与字段解释。

## 技术栈

- JDK 21
- Kotlin 2.1.0
- Compose Multiplatform Desktop 1.7.3
- Gradle Kotlin DSL 与 Version Catalog
- SQLite JDBC 3.46.1.3
- jSerialComm 2.11.0
- Kotest 5.9.1 与 MockK 1.13.13
- SLF4J 2.0.16

## 模块结构

```text
pda-cross/
├── app/                  Compose Desktop 应用、页面、应用服务、启动引导
├── core/
│   ├── codec/            Hex、BCD、ASCII、Base64、XOR、LRC、Hash 等编码工具
│   ├── crypto/           DES/3DES/AES/SM4/RSA/SM2、MAC 与 padding
│   ├── emvtlv/           BER-TLV 解析、EMV 标签解释器与字典
│   ├── iso8583/          ISO8583 bitmap、pack、unpack
│   ├── nac/              NAC frame、自动应答、规则匹配、ARQC/ARPC
│   ├── storage/          SQLite schema、DAO、DMP 导入导出、种子数据
│   └── transport/        TCP/SSL NAC server、开发证书、发送结果模型
├── docs/                 设计记录、handoff 与优化任务
├── gradle/               Version catalog
└── README.md
```

## 环境准备

确认本机可用 JDK 21：

```bash
java -version
```

项目使用 Gradle Wrapper，不需要单独安装 Gradle：

```bash
./gradlew --version
```

## 运行

启动桌面应用：

```bash
./gradlew :app:run
```

查看命令行参数：

```bash
./gradlew :app:run --args="-help"
```

支持的参数：

```text
pda-cross [-func X] [-template f.json] [-ip A] [-port N] [-com COM3] [-baudrate B] [-start] [-help] [-version]
```

常用示例：

```bash
./gradlew :app:run --args="-func Nac"
./gradlew :app:run --args="-func Socket -ip 127.0.0.1 -port 9000"
./gradlew :app:run --args="-func SerMon -com /dev/tty.usbserial -baudrate 115200"
```

## 数据与初始化

应用启动时会打开用户数据目录下的 SQLite 数据库：

```text
~/Library/Application Support/pda-cross/pda.db
```

首次启动时，如果 `t_sysparam` 为空，会自动导入内置的 `app/src/main/resources/BMI.dmp`。EMV 标签、ICC 日志分类和 ICC 状态码字典使用 seed 数据幂等补种：

```text
core/storage/src/main/resources/emvtlv_seed.tsv
core/storage/src/main/resources/iccloginfo_seed.tsv
```

## 测试

运行全部测试：

```bash
./gradlew test
```

运行完整构建与测试：

```bash
./gradlew build
```

运行单个模块测试：

```bash
./gradlew :core:storage:test
./gradlew :core:nac:test
./gradlew :app:test
```

运行指定测试：

```bash
./gradlew :app:test --tests "cross.pda.app.nac.NacServerControllerTest"
```

## 打包

生成 macOS DMG：

```bash
./gradlew :app:packageDmg
```

当前 native package 名称为 `PDA Cross`，版本为 `1.0.0`。DMG 产物会生成到 Compose Desktop 默认输出目录，并复制一份到项目父目录：

```text
app/build/compose/binaries/main/dmg/PDA Cross-1.0.0.dmg
../PDA Cross-1.0.0.dmg
```

## 开发约定

- 业务数据通过 `core/storage` 中的 DAO 访问共享 SQLite 连接。
- NAC 自动应答逻辑位于 `core/nac`，桌面控制层位于 `app/src/main/kotlin/cross/pda/app/nac`。
- UI 状态与页面逻辑位于 `app/src/main/kotlin/cross/pda/app/ui`。
- 修改行为前优先补充或调整回归测试。
- 提交前至少运行 `./gradlew test` 和 `./gradlew build`。

## 当前状态

项目仍处于持续迁移与打磨阶段，重点覆盖 macOS 桌面使用场景。Windows MSI 配置已保留在 Compose Desktop native distribution 中，但当前主要验证目标是 macOS。

# pda-cross

macOS 桌面版 PDA（POS Development Assistant）重写，基于 Kotlin + Compose Multiplatform Desktop。

## 背景

本项目是对 Windows 原生 PDA v10.0（PAX Technology）的跨平台重写，仅保留 12 个核心功能页面：

`Des / Mac / Xor / Nac / Proxy / Socket / Bitmap / Icc / File / SerMon / EmvFlow / EmvTLV`

原设计、UI 清单、Roadmap 见 `../PDA_V10_outputs/`。

## 技术栈

- JDK 21 (LTS)
- Kotlin 2.1.0
- Compose Multiplatform 1.7.3 (Desktop / macOS arm64)
- Gradle 9.x（Kotlin DSL + Version Catalog）
- Kotest 5 + MockK（测试）
- SLF4J（日志）
- BouncyCastle（加密；后续阶段引入）

## 模块

```
pda-cross/
├── app/                   Compose Desktop 壳（UI + 应用层）
└── core/
    ├── codec/             Hex/BCD/ASCII/Base64/XOR/LRC/Hash
    ├── crypto/            DES/3DES/AES/SM4/RSA/SM2/MAC
    ├── iso8583/           Bitmap + Pack/Unpack
    ├── emv/               BER-TLV + ARQC/ARPC
    ├── transport/         TCP/NAC/Proxy/Socket
    ├── icc/               javax.smartcardio
    ├── sermon/            串口监控
    └── storage/           SQLite
```

## 常用命令

```bash
./gradlew build              # 构建 + 测试
./gradlew :app:run           # 启动桌面应用
./gradlew :app:packageDmg    # 打包 macOS .dmg
./gradlew test               # 仅跑所有测试
./gradlew :core:codec:test   # 跑单个模块的测试
```

## Roadmap

分 8 阶段递进，详见 `../PDA_V10_outputs/plans/01_rewrite_roadmap.md`。

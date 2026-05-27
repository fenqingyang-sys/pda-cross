# Code Review 优化任务

日期：2026-05-27

目标：落实 code review 中影响稳定性、并发安全和打包可维护性的优化，保持现有业务逻辑不变，并通过编译与测试验证。

## 范围

- 启动引导：`BMI.dmp` 导入与 EMV/ICC 字典 seed 解耦，已有 profile 时仍可幂等补种缺失字典。
- 存储并发：统一共享 SQLite 连接的 DAO 锁策略，避免 UI 线程和 NAC worker 线程直接交错访问同一 `Connection`。
- NAC 连接状态：TCP peer 自然断开、idle timeout、one-txn 关闭时向控制层派发关闭事件，避免 UI 连接状态滞留。
- 线程边界：NAC UI 订阅 worker 事件时切回 Compose 协程上下文再改状态。
- 串口 I/O：串口 open/close 的阻塞调用切到 IO dispatcher，避免 UI 协程被 JNI/OS 调用阻塞。
- 打包脚本：DMG 拷贝任务去掉硬编码版本名和强制 out-of-date，改为可缓存、可维护的任务声明。

## 验收

- [x] 新增/调整回归测试覆盖上述行为。
- [x] `./gradlew test` 通过。
- [x] `./gradlew build` 通过。
- [x] 不改动无关代码，不重排未触及区域。

## 执行结果

- 已完成启动字典幂等补种、共享 SQLite DAO 锁、NAC 自然断连事件、UI 事件线程切换、串口 IO dispatcher、DMG 任务声明优化。
- 已通过针对性回归测试、`./gradlew :core:storage:test`、`./gradlew test`、`./gradlew build`。

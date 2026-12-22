# Cleanroom 测试记录（1.0.0，2026-12-22）

## 搭建

- 全新目录 `/tmp/si-cleanroom`：tar 复制工作树（排除 target/.git/.idea），全新 `mvn package`（代理下全量解析依赖）。
- 全新服务端目录 `/tmp/si-paper-test`：Paper 1.20.4 build 499（Fill API v3 下载，sha256 校验通过）、`eula.txt=true`、插件放入 `plugins/`。JDK 17（/usr/lib/jvm/java-17-openjdk-amd64），-Xmx2G。

## 命令与结果

| 步骤 | 命令 | 结果 |
|---|---|---|
| 干净构建 | mvn package | BUILD_EXIT=0，jar 93496B 与主目录一致 |
| 首次启动 | timeout 120 java -jar paper.jar nogui | 6 模块注册，`Done (16.792s)`，零 ERROR/Exception |
| 生成验证 | plugins/SulfurIndustry/blockstore.json | 真实矿脉记录（硫磺块坐标连续成串，如 x:171-173/z:168-169），ChunkLoadEvent 生成链路实测生效 |
| 优雅停机 | timeout 发 SIGTERM | `Disabling SulfurIndustry`，4 个持久化文件（blockstore/cauldrons/pollution/config）落盘 |
| 命令冒烟 | console: sulfur pollution / reload / give | 路由与参数校验正常：pollution 提示用法（console 无区块上下文，符合设计）、reload 成功、give 玩家守卫生效 |
| 二次启动 | 同上 | `Done (6.164s)`，热启动正常 |

## 说明

- console 中文回显在 headless 下显示为 `??`（编码降级），客户端内为正常 Adventure Component，非缺陷。
- 运行时玩法行为（酿造结算/镀金取件/酸雨结算/H2S 挥发）无玩家会话，未覆盖；列入「已知未覆盖」待测试服实机回归。
- 完成后已清理 `/tmp/si-cleanroom`、`/tmp/si-paper-test` 及全部进程（无遗留）。
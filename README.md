# 电池信息（BatteryLens）— 通用机型识别版

与「充电温控」配套的通用电池/充电信息读取应用。**只读**，不写任何节点、不修改系统设置、不做温控解除，目标是在尽量多的机型/环境上把电池与充电信息显示出来。

## 截图

| 主界面 | 卡片说明 |
| --- | --- |
| ![主界面](screenshots/main.jpg) | ![卡片说明](screenshots/detail.jpg) |

## 功能

- 自动识别设备：厂商 + 型号、Android 版本、机型配置档（vivo/iQOO 增强、小米/Redmi/POCO、OPPO/一加/realme、华为/荣耀、三星、摩托罗拉、Pixel、通用扫描）。
- 电池参数：电量、充电状态、充电器类型、电池温度、电压、电流、电池端功率、满充容量、设计容量、循环次数、健康状态、电池技术。
- 充电与温控（识别到才有数值，否则显示 —）：适配器功率、快充电流、总线电流、充电速度档、充电 IC 温度、主板温度、连接器温度、USB 口温度、`fchg_fcc_ma`、`htccc_enable`（vivo/iQOO 的 CMS/VFCS 节点；其他机型自动走通用扫描）。
- 温度传感器：`/sys/class/thermal/thermal_zone*`，优先显示电池/充电/USB/主板 NTC，再显示 CPU/GPU/SoC 等（最多 12 个）。
- 其他已识别节点：`/sys/class/power_supply/*` 下所有 charger/USB/无线等条目 + 厂商未映射节点（如 ac、primary_chg、mtk-gauge、vivo chg_type 等）。
- 每约 2 秒自动刷新；右上角通道徽标可点开看当前读取方式说明；有「重新检测」「授权 Shizuku」按钮。

## 读取通道（按优先级自动选择）

1. **应用直读**：`/system/bin/sh` 以应用自身 uid 读取 sysfs（很多机型 `power_supply` 可被普通应用读取）。
2. **Shizuku**（含 Sui）：检测到 Shizuku 服务在运行且已授权时，通过 Shizuku 以 shell/root 身份读取 sysfs。首次会自动请求授权，也可点「授权 Shizuku」。
3. **Root**：通过 `su` 以 root 身份读取（Magisk / KernelSU 等已授权环境）。
4. **系统 API**：始终可用的兜底 —— Android `BatteryManager` 电池广播（电量、状态、温度、电压、健康、技术、充电器类型）。无 shell / 无 root / 无 Shizuku 时也能显示这些基础信息。

通道失效（Shizuku 退出、权限被撤销等）会自动退回系统 API 并在 30 秒后重试；点「重新检测」可立即重试。

## 兼容性说明

- 机型识别基于通用 Linux `power_supply` 框架 + Android BatteryManager，并额外探测 vivo/iQOO 的 `/sys/class/cms_class`、`/sys/class/vfcs_class`。
- 不同厂商的节点路径、单位（μV/mV、μA/mA、0.1℃/m℃）和含义不完全一致，应用已做常见单位归一化；仍然可能缺失或偏差，数值仅供参考。
- 其他厂商的私有快充节点（如 OPPO/一加、华为、小米私有节点）未逐一适配，但会出现在「其他已识别节点」里。
- 仅用于信息查看，不提供也不建议用于绕过温控/充电保护。

## 安装与使用

1. 安装 `/sdcard/Download/电池信息/电池信息-1.0.apk`。
2. 直接打开：能用什么通道会自动选什么（右上角徽标显示：应用直读 / Shizuku / Root / 系统 API）。
3. 想读取更多节点：
   - **Shizuku**：确保 Shizuku（或 Sui）已启动，打开应用点「授权 Shizuku」或等待自动弹窗，在 Shizuku 中允许即可。
   - **Root**：在 KernelSU/Magisk 中允许本应用超级用户（部分 KernelSU 环境对新应用隐藏 su，此时优先用 Shizuku）。
   - 无 root / 无 Shizuku：只显示系统 API 基础数据，属正常现象。

## Shizuku API 依赖

`app/libs/` 内的 jar 提取自 Maven 官方包：`dev.rikka.shizuku:api:13.1.5`、`provider:13.1.5`、`aidl:13.1.5`、`shared:13.1.5`（MIT License）以及 `androidx.annotation:annotation:1.3.0`（Apache-2.0）。

## 源码与构建

- 源码：`/sdcard/Download/电池信息/app/`（Java，无 AndroidX；`libs/` 内为 Shizuku API 13.1.5 官方 AAR 提取的 jar 及 annotation）。
- 构建脚本：`build.sh`（aapt + javac + d8 + zipalign + apksigner，与「充电温控」同一套本机工具链）。
- 清单中已包含 `rikka.shizuku.ShizukuProvider` 与 `moe.shizuku.manager.permission.API_V23` 权限。

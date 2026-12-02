# FreeMOMO Memory Engine

本目录中的算法模块是纯 Kotlin/JVM 实现，不依赖 Android SDK。

## 上游公开算法

- `DHP/DhpModel.kt` 实现 SSP-MMC 研究使用的初始半衰期及成功回忆/遗忘状态转移公式。
- `SSP-MMC/SspMmcPolicySolver.kt` 按公开 `algo/main.cpp` 中的状态网格、间隔搜索边界、回忆/遗忘代价及 Bellman 更新求解复习间隔。
- 核心公式在默认个人因子 `1.0` 和默认偏好下对齐公开实现。运行时对数值边界的处理以及求解迭代上限属于 Kotlin 实现细节。

## FreeMOMO 适配层

- `algorithm_adapter/SspMmcMemoryEngine.kt` 将单词状态、历史和复习日期接入 DHP 与 SSP-MMC。
- “模糊”是 FreeMOMO 的三档反馈扩展，上游研究模型使用二元回忆结果。
- “模糊”与“忘记”的同日重现、个人记忆因子、熟知状态和可调目标保留率都是客户端适配规则。默认个人因子为 `1.0`，默认目标保留率为 `0.86`。
- 上游仓库还包含 HLR 研究基线。HLR 需要训练得到的模型权重，本工程不打包该训练模型，也不提供伪造的 HLR 权重。

## 校验

`tests/MemoryEngineTest.kt` 覆盖 DHP 公式数值对照、首次学习初始化、状态演化、复习间隔、历史重放、时区/学习日边界和极端输入。

完整来源及 MIT 许可文本见项目根目录 `THIRD_PARTY_NOTICES.md`。

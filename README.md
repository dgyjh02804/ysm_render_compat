# YSM × Halo Mods 兼容桥接

桥接 [YSM (Yes Steve Model)](https://ysm.cfpa.team/) 和各种光环 Mod（GoetyRevelation、Goety、FantasyEnding）的渲染兼容性。

## 问题

YSM 通过 Mixin 在 `EntityRenderDispatcher.render()` 级别拦截玩家渲染，绕过原版 `PlayerRenderer`。以下 Mod 的光环/物品通过 CuriosLayer 或自定义 Layer 依赖原版渲染管线，YSM 会跳过这些图层，导致效果不显示或显示在错误位置：

- **GoetyRevelation**：`PlayerHaloLayer`（Ascension Halo / Broken Halo）
- **RevelationFix**：`OdamaneHaloLayer`（halo_of_the_end）
- **Goety**：`WearRenderer`（unholy_hat / unholy_hat_halo）
- **FantasyEnding**：`DomainOfFadeRenderer`（the_domain_of_fade）

## 解决方案

使用 Forge `RenderLivingEvent.Post` 事件 + Mixin `@Accessor` 在 YSM 渲染完成后手动重放光环图层。

- **仅一个 Accessor Mixin** — 暴露 `LivingEntityRenderer` 的 `layers` 和 `model` 字段，不修改任何逻辑
- **只渲染光环层** — 跳过手柄物品、盔甲、披风等 YSM 已处理的层，避免双重渲染
- **每种光环独立配置** — 6 种光环各有独立的 X/Y/Z 位置偏移和旋转角度 + enabled 开关
- **仅渲染光环** — 通过物品检测，只渲染指定的光环物品，不渲染其他 Curios 物品（如不洁长袍、暗黑帽等）
- **通用 Curios 检测** — 支持通过 Curios API 直接检测物品佩戴状态，不依赖特定 Mod 的工具类
- **Buffer 刷新修复** — `OdamaneHaloLayer` 内部使用主 BufferSource 渲染但不调用 `endBatch()`，兼容层在所有光环渲染后显式提交缓冲区
- **Mod 可选加载** — GoetyRevelation / FantasyEnding 均为可选项，检测到哪个 Mod 加载就激活对应代码

## 构建

### 前置条件
- JDK 17
- 网络连接（首次构建需下载 ForgeGradle 和 Minecraft Forge 1.20.1）

### 步骤

```bash
./gradlew build
```

构建产物：`build/libs/ysm_render_compat-1.0.16.jar`

## 使用

将以下 Mod 放入 Minecraft 1.20.1 Forge 的 `mods/` 文件夹：

1. **YSM** (Yes Steve Model) — 必需，支持 `2.6.5`
2. **ysm_render_compat**（本 Mod）
3. **Curios** — 必需，支持 `5.14.1`
4. **Goety** — 可选，GoetyRevelation 的前置，支持 `2.5.35.1` ~ `2.5.55.4`
5. **GoetyRevelation** — 可选，支持 `2.2.6fix` ~ `2.3.3fix(1)`
6. **FantasyEnding** — 可选，支持 `2.7.15` ~ `2.7.20`
7. **Icarus**（伊卡洛斯）— 可选，支持 `2.14.1`（需同时安装其必装前置 Caelus API、Resourceful Config、Common Network）
8. 其他前置：Patchouli；GoetyRevelation 2.3.x 还需 EndingLibrary

### 配置

进游戏 → Mods → 找到 YSM 渲染兼容 → Config（齿轮图标）→ 每种光环可独立调整位置和旋转：

| 光环 | 位置 X/Y/Z (px) | 旋转 X/Y/Z (°) | 大小 (scale) |
|---|---|---|---|
| `ascension_halo` | 0 / 30 / -8 | -90 / 0 / 0 | 1.0 |
| `broken_halo` | 0 / 30 / -8 | -90 / 0 / 0 | 1.0 |
| `halo_of_the_end` | 0 / 20 / -5 | 0 / 0 / 180 | 1.0 |
| `unholy_hat` | 0 / 22 / 0 | 0 / 0 / 180 | 1.0 |
| `unholy_hat_halo` | 0 / 22 / 0 | 0 / 0 / 180 | 1.0 |
| `the_domain_of_fade` | 0 / 20 / 2 | 0 / 0 / 180 | 1.0 |

- 位置单位：像素（1 格 = 16 像素）。X = 左右、Y = 上下、Z = 前后
- 旋转单位：度。X = 俯仰、Y = 偏航、Z = 翻滚
- 大小单位：倍数。1.0 = 原始大小，2.0 = 两倍大，范围 0.1 ~ 10.0
- 每种光环均可通过 `enabled` 选项独立开关渲染

## 技术架构

```
RenderLivingEvent.Post 触发
    │
    ├── 非 AbstractClientPlayer? → 跳过
    ├── renderer instanceof PlayerRenderer? → 跳过（原版已处理）
    │
    └── 只渲染光环相关层:
        ├── PlayerHaloLayer (GoetyRevelation)
        │   ├── enabled? + hasBrokenHalo()? → 应用 broken_halo 配置
        │   └── enabled? + hasHalo()?       → 应用 ascension_halo 配置
        └── 直接调用 ICurioRenderer（不经过 CuriosLayer）
            ├── enabled? + hasOdamane()?       → 应用 halo_of_the_end 配置
            ├── enabled? + hasUnholyHat()?     → 应用 unholy_hat 配置
            ├── enabled? + hasUnholyHatHalo()? → 应用 unholy_hat_halo 配置
            └── enabled? + hasDomainOfFade()?  → 应用 the_domain_of_fade 配置
            │
            ├── setupAnim() 动画化 PlayerRenderer 模型（修复头部旋转跟踪）
            ├── 类型感知的位置偏移 + 旋转（每种光环独立可配）
            ├── 直接 ICurioRenderer 调用 — 完全隔离，不会渲染不洁长袍等无关物品
            ├── 每种光环独立 enabled 开关，可在配置中单独关闭
            ├── 每个光环独立 pushPose/popPose 隔离
            └── endBatch() 刷新主 BufferSource（修复终末之环不显示）
```

**光环类型识别：**
- `PlayerHaloLayer` 内部通过 `ATAHelper.hasHalo()` / `hasBrokenHalo()` 判断纹理。本 Mod 通过反射调用同一方法区分 ascension_halo 和 broken_halo。
- Curios 物品不再通过 `CuriosLayer` 批量渲染（会带上无关物品）。本 Mod 改为通过反射调用 `ICuriosItemHandler.findCurios(Item)` 取得 `SlotResult`，使用 Curios 生成的真实 `SlotContext`（其 `visible()` 来自 `ICurioStacksHandler.getRenders()`，被隐藏的饰品跳过）、`CuriosRendererRegistry.getRenderer()` 取得 `ICurioRenderer` 后调用 `ICurioRenderer.render()`，确保**仅目标光环的 ICurioRenderer 被调用**，完全隔离不洁长袍等其他 Curios 物品。
- 通用 Curios 检测机制使本 Mod 无需依赖特定 Mod 的工具类：任何通过 Curios API 注册的物品均可检测和渲染。

**Buffer 刷新：** `OdamaneHaloLayer.render()` 创建独立 BufferSource 渲染光环几何体，但在非 shader / 非特效路径下不调用 `endBatch()`。兼容层在所有图层渲染完成后显式调用 `mc.renderBuffers().bufferSource().endBatch()` 提交缓冲区，确保终末之环可见。

## 更新日志

### 1.0.16
- **适配 Curios 饰品栏隐藏**：被隐藏的终末之环/不洁圣冠/不洁圣冠光环/泡影之领域不再重放；使用真实 `SlotContext`
  - 重放前先通过 `ICuriosItemHandler.findCurios(Item)` 读取每份已装备的 `SlotResult`，按真实 `SlotContext.visible()`（即 Curios 用 `ICurioStacksHandler.getRenders()` 判断隐藏的开关）跳过隐藏项；`identifier/index/cosmetic/visible` 均取自 Curios 自己构造的 `SlotContext`，不再硬编码 `"head"` / 索引 0 / `visible=true`
  - 同一物品有多份可见 stack 时，每份都按各自的真实 `SlotContext` 重放一次；全部隐藏时不重放
  - 找不到 Curios 相关 API（或反射失败）时只警告一次并跳过 Curios 光环重放，不崩溃
- **Icarus 翅膀可选重放 + 两状态独立配置**（Icarus 2.14.1，Forge 1.20.1）：Icarus 的 83 个 `icarus:*_wings` 由自定义 `RenderLayer` `dev.cammiescorner.icarus.client.renderers.WingsLayer` 绘制（不是 `ICurioRenderer`）。层循环按**全限定类名**精确命中它，直接调用该 `renderLayer(...)` 重放；是否有翅膀、颜色、模型与附魔光泽都由 Icarus 自己的层处理，本 Mod 不按物品 id 判断
  - 新增配置节 `[icarus]`：`enabled` 默认 `true`；`[icarus.normal]` 与 `[icarus.flying]` 为两个独立状态，判据 `player.isFallFlying()`（`flying` = 鞘翅/翅膀滑翔，`normal` = 其余，**包含蹲下**；与 Icarus 上游 `WingEntityModel.setupAnim` 选择 `State.FLYING` 的判据一致）
  - 每个状态各有：`scale`（默认 `1.0`，范围 `0.1` ~ `10.0`）、`position.xOffset` / `yOffset` / `zOffset`（默认 `normal` 0 / **-7** / 0，`flying` 0 / **2** / 0，范围 `-128` ~ `128`）、`rotation.xRot` / `yRot` / `zRot`（默认 `0`，范围 `-180` ~ `180`）
  - 坐标空间：`general/useVanillaModelSpace=false`（默认）时，Icarus 分支自行补齐原版模型空间的 `scale(-1,-1,1)` + `translate(0,-1.501,0)`，再叠加该状态的 offsets（translate→rotate→scale）；该开关为 `true` 时外层已做，不重复补
  - Icarus 的 Curios 槽隐藏不在本分支处理（上游 `WingsLayer` 本身也不看 hide）；上面四个 Curios 光环的隐藏逻辑保持不变
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.16.jar`

### 1.0.15
- 🔬 **本版同样只有日志，不改任何行为**：目的只有一个 —— 查清**我们的重放到底是"谁的事件"触发的**
- ❓ **要查的矛盾（1.0.14 实测）**
  - `[fe]` 行里 `ler/s` = 12~243（每秒有大量 `LivingEntityRenderer.render` 调用），但 **`lerPlayer` 恒为 0** ⇒ **本地玩家的模型一次都没经过 `LivingEntityRenderer.render`**（探针字节码已核，比较是对的）
  - 而本 mod 的重放**只从 `RenderLivingEvent.Post` 出发**，那个事件由 Forge 在 `LivingEntityRenderer.render` **内部**发出（`LivingEntityRenderer.java` L137，`popPose()` 之后）⇒ 本地玩家若从不经过那个方法，**我们的重放就不该被本地玩家触发**
  - 可用户**确实能在自己角色身上看到光环** ⇒ 必须回答三个问题：**触发的是哪个实体？渲染器是哪个类？是不是本地玩家？**
- 📋 `[fe]` 行**末尾追加 5 个字段**（前面 10 项一字不动）
  - 记录点：`YsmRenderCompatClient.onRenderLivingPost` 里、**调用 `GoetyLayerRenderer.renderEffects(...)` 之前**（全 mod 唯一真正执行重放的地方），值存进 `ReRenderProbe` 的静态字段，整段包在 `try/catch (Throwable)` 里

    | 新字段 | 含义 |
    | --- | --- |
    | `evtEntity` | 该秒内**最后一次**重放的触发实体，格式 `显示名(类名)`，例如 `Steve(RemotePlayer)` |
    | `evtRenderer` | 同一个事件的渲染器**全限定类名**（例如 `net.minecraft.client.renderer.entity.player.PlayerRenderer`；**若出现 `com.elfmcys.yesstevemodel.…` 就是 YSM 自己的渲染器**） |
    | `evtIsPlayer` | 那个实体**是不是本地玩家**（`true` / `false`） |
    | `replayPlayer/s` | 这一秒里**触发者 == 本地玩家**的重放次数 |
    | `replayOther/s` | 这一秒里**其他实体**触发的重放次数 |
  - 三个 `evtXxx` 取"**这一秒内最后一次**"的值，**每秒清零**；该秒一次重放都没有 ⇒ 打 `-`；两个计数器同样是**每秒增量**（和 `reRender/s` 同一读法）
  - ⚠️ 触发实体**必然是玩家**：事件处理里有 `event.getEntity() instanceof AbstractClientPlayer` 这道过滤（不是玩家就直接 return，重放根本不会跑）⇒ `evtEntity` 只可能是**本地玩家**或**别的玩家 / 皮肤替身**，不会是普通生物
- ✅ **判据（三条，互斥）**
  1. `replayPlayer/s + replayOther/s == 0`（且 `evtEntity=-`）⇒ **这一秒我们根本没重放过** ⇒ 用户看到的光环**不是本 mod 画的**，得去查是谁画的（`hook` / `rer` 两条通道，或 YSM / 饰品 mod 自己）
  2. `evtIsPlayer=false`（`evtEntity` 是**别的玩家 / 皮肤替身**）⇒ **重放被别的实体触发、却在画玩家的光环** ⇒ 这正是**光环位置漂移**的候选解释（画的时候用的是那个触发实体的 PoseStack / 朝向）
  3. `evtIsPlayer=true`（而 `lerPlayer` 仍是 0）⇒ **触发路径不是 `LivingEntityRenderer.render`** —— YSM 有自己的渲染入口，或者这个事件是别人代发的
- 📌 **本版不改任何行为**：只加日志字段与计数器；渲染逻辑、既有探针（`ler` / `rer` / `hook` 三通道）一字不动
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.15.jar`

### 1.0.14
- 🔬 **本版只有一个东西：一个探针（三通道计数）**。不改渲染逻辑、不做修复 —— 目的是核实那条主假设：**FantasyEnding 在 YSM 渲染路径上把玩家实体又画了一遍**（两份模型变换略有差异 ⇒ 部件缝隙处交替露头，表现为随视角变化的细白点线）
  - 背景（已确定的两条事实）：白线**跟着「泡影之领域」那件饰品**（卸下即消失）；**不需要我们的重放**（`the_domain_of_fade.enabled=false` 复测无效）⇒ 第二遍绘制不是我们这侧发出的
- 🔬 **三条通道**（各自独立计数，谁也不覆盖谁）
  1. **`rer`** = FantasyEnding 自己的**整实体重绘工具** `com.mega.uom.client.render.RendererUtils.render` / `renderEntity` —— 这正是"把实体重画一遍"最直接的那条路
  2. **`hook`** = FantasyEnding 的客户端渲染钩子 `com.mega.uom.event.eventhandler.client.ClientHooks.afterLevelBeforeRenderStackModify` —— 任何围着实体渲染做手脚的地方都得经过它
  3. **`ler`** = **任何人**调 `net.minecraft.client.renderer.entity.LivingEntityRenderer.render` —— 这条故意不区分调用者，就算第二遍走的是没人想到的路径也能量到
- 📋 日志：`general/logRenderState = true` 时，**每秒一行**（独立于 `[state]` 行；默认 `logRenderState=false` ⇒ 一行都不打）
  - `[fe] reRender/s={} living={} entity={} fePlayer={} hook/s={} hookPlayer={} ler/s={} lerPlayer={} lastRenderer={} lastEntity={}`
  - 每个数字都是**上一秒的增量**（和 `[state]` 行的 `calls/s` 同一种读法）：

    | 字段 | 含义 |
    | --- | --- |
    | `reRender/s` | 通道① 两个入口合计每秒被调几次 |
    | `living` / `entity` | 通道① 分账：走 `render(LivingEntityRenderer,…)` 的 / 走 `renderEntity(EntityRenderer,…)` 的 |
    | `fePlayer` | 通道① 里**实体 == 本地玩家**的次数 |
    | `hook/s` / `hookPlayer` | 通道② 被调次数 / 其中本地玩家的次数 |
    | `ler/s` / `lerPlayer` | 通道③ 被调次数（**含所有生物**）/ 其中本地玩家的次数 |
    | `lastRenderer` | 该秒内**最后一次本地玩家**调用时的渲染器类名，带通道前缀 `rer:` / `hook:` / `ler:`（例如 `ler:PlayerRenderer`，可看出是原版 `PlayerRenderer` 还是 YSM 自己的渲染器）；**`-` = 该秒三条通道一次都没被调用** |
    | `lastEntity` | 同一次调用的实体显示名（本地玩家就是玩家名） |
  - **判据：`fePlayer` 或 `hookPlayer` 或 `lerPlayer` > 0 ⇒ 有人每帧把本地玩家重绘了一遍**；三个恒为 0 ⇒ 这条假设否证
  - ⚠️ **`lerPlayer` 要配着帧率读**：第三人称下原版路径**本来**就每帧为本地玩家调一次 `LivingEntityRenderer.render` ⇒ `lerPlayer ≈ 帧率` 是正常的；**`≈ 2×帧率` 才是"被画了两遍"**。第一人称下本地玩家根本不渲染，这一项会是 0。**带饰品 / 卸下饰品两次运行对比，看哪一项变化**，是最稳的读法
- 🛡️ 容错：这三个 Mixin 的目标里有两个是 **FantasyEnding 的类**（用户哪天卸掉 FantasyEnding 它们就不存在）
  - 目标类用**字符串**写（`targets = "…"`）而不是 import —— 第三方类不在编译期 classpath 上
  - mixin 配置的 **config 级 `"required"` 改成 `false`**（原来 `true`）⇒ 目标缺失时 Mixin 只记一条 warning、跳过这个 mixin，**不会让游戏崩**
  - 三个注入体**全部包在 `try/catch (Throwable)`** 里，只计数；探针自身出错最多打一行 `[fe] probe call failed …`（只打一次）
- 📐 描述符不是猜的，是对**实际发布的 jar** 用 `javap` 实测（`[梦幻终焉] fantasy_ending-1.20.1-2.7.20-all.jar`）:
  - `RendererUtils` 里**有两个 `render`**（一个画实体、一个画物品）⇒ 必须用完整描述符消歧：`render(Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V`；另一个是 `renderEntity(Lnet/minecraft/client/renderer/entity/EntityRenderer;Lnet/minecraft/world/entity/Entity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V`
  - `ClientHooks.afterLevelBeforeRenderStackModify` = `(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;FZLnet/minecraft/world/entity/LivingEntity;)V`
  - `LivingEntityRenderer.render` = `(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V`（这条走**普通重映射**，和既有 accessor mixin 同一套；运行时名字是 `m_7392_`）
  - ⚠️ 两个 FantasyEnding 目标的方法都是 **static** ⇒ 处理体必须 static；`LivingEntityRenderer.render` 是实例方法 ⇒ 处理体必须**非 static**（Mixin 的判据是"处理体 static 修饰符必须与目标一致"，写反了注入不上去）。`ler` 那条要的就是非 static —— 只有这样才拿得到 `this`（真正的渲染器实例），`lastRenderer` 里的类名就是它
- 📌 另外记了一笔 `ferThisFrame`（通道① 在**当前这一帧**内被调了几次，每帧清零）—— 但**这条日志行里没有它的位置**（行格式是约定死的）：一次都没打出来，别以为它没在记
- ⚠️ **本版不修任何东西**：白线是否消失**未验证**；这一版只回答"有没有人在重绘本地玩家、是哪条路"
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.14.jar`

### 1.0.13
- 🔬 新现象（用户实机）：模型上的**细白点线会随视角转动而变化**
  - 判据：**贴在模型上的纹理 / 几何不会因为视角而改变位置**；会变，说明是**两个几乎重合的表面互相穿插** —— 穿插出来的交线本来就取决于看的方向
  - 典型成因：**模型被画了两遍，第二遍带着「略微不同的变换」**（同一份几何、同一个纹理，只有矩阵差一点点，于是两遍的深度几乎相同、按视角交替露头 ⇒ 点状 / 虚线状白线）
  - 本轮就查这一条：**我们这侧唯一能造出「第二遍变换不同」的机制** = 重放时第三方渲染器把 **PoseStack 弄坏了**（① push 了没 pop / pop 多了；② 直接改顶层矩阵没还原）⇒ 之后 YSM 再画模型用的就是被污染的矩阵
- 🔴 新增 **PoseStack 完整性检查**（本轮主体）
  - 做法：**每一次调用第三方渲染器**（`renderSingleCurioItem` 里调 `ICurioRenderer.render` 那条路径、`renderEffects` 里调 `renderLayer(...)` 的地方）在调用**前**拷贝一份顶层矩阵（`new Matrix4f(poseStack.last().pose())`），调用**后**再读一次，比较 **16 个元素的最大绝对差**
    - 检查点放在 `popPose()` **之前** —— pop 掉之后这一层就没有可比、可修的矩阵了
  - 判据：最大差 **> `1.0E-4`** 即认定「不是同一个矩阵」⇒ 记一笔（限流，见下）
  - **整个重放体也做一次同样的检查**：`poseStack.pushPose()`（重放开始）**之前**记下顶层矩阵，重放体自己的 `popPose()` **之后**比对
    - 这一条专门抓**push/pop 不配对**：第三方 push 了没 pop，我们那次 `popPose()` 就会**弹掉它那一层**，而我们自己的那层留在栈上 ⇒ 这一帧后面 YSM 的每一次绘制都带着它（正是「模型被第二遍画、位置略偏」的形态）
    - 栈被弹空时 `last()` 会抛异常 ⇒ 记成 `Infinity`（日志里一眼可见），此时无法就地还原，只能记录
    - 顶层矩阵里出现 **`NaN`** 时同样记成 `Infinity`（NaN 让所有 `>` 比较都为假，不特判的话「矩阵已经坏成 NaN」反而会被静默读成 `0.0`，成为这个检查唯一看不见的损坏形态）
- ⚙️ 新增配置 `general/restorePoseStackAfterReplay`（**默认 `true`**，游戏内改完即时生效、**不用重启**）
  - 打开时：把调用前实测的那份顶层矩阵**原地写回**（`poseStack.last().pose().set(before)`）
  - 关掉时：**只测量、不修改**（保留这条判据用于 A/B）
- 📋 日志：`[state]` 行的**最末尾**追加 `poseLeak={} poseLeakSrc={}`
  - `poseLeak` = **上一秒内**出现过的最大泄漏量（`%.6g`，没有泄漏就打 `0.0`）；`poseLeakSrc` = 造成它的渲染器名字（没有就打 `-`，形如 `curio/fantasy_ending:the_domain_of_fade/DomainOfFadeRenderer`、`layer/PlayerHaloLayer`、`replay`，栈被弹空则带 `/empty-stack` 后缀）
  - **判据：`poseLeak > 0` 即证明第三方渲染器污染了 PoseStack**（这类值一秒只打一行、打完清零 —— 泄漏本身**不逐次打日志**，否则一个坏渲染器每秒能刷几千行）
  - 两个字段**加在整行最后**，`out1` / `out2` 两段一字不动 ⇒ `out2 == in` 那条现成判据（按字段名比对）不受影响
- 🔬 新增**第二路泄漏探针 `mvLeak`**（模型视图矩阵，与 `poseLeak` 并列，同样一秒一汇总、打完清零，字段 `mvLeak={} mvLeakSrc={}` 接在 `poseLeakSrc={}` 之后，仍在整行最末尾）
  - 取法：重放**前**取一份 `new Matrix4f(RenderSystem.getModelViewMatrix())` 拷贝，重放**后**再取一次 `RenderSystem.getModelViewMatrix()`，16 元素最大绝对差 `> 1.0E-4` 即记为泄漏（并记录来源，如 `replay`；读不到则记 `Infinity` 并带 `/unreadable`、`/null` 后缀）
  - **背景**：用户实例配置里 `general/restoreModelViewMatrix = false`（1.0.8 那次 A/B 的残留）⇒ **矩阵恢复一直没生效**；而「模型第二遍绘制带着略不同变换」这一现象，正好可能就是它造成的（第三方渲染器调 `RenderSystem.applyModelViewMatrix()` 会把当时那个 PoseStack 压进模型视图矩阵且不还原）
  - **关于「只写矩阵、没管 model-view 栈」这个问题，如实说明（`javap` 对 1.20.1 jar 实测）**：
    - `getModelViewMatrix()` 返回的是**字段** `modelViewMatrix`；`getModelViewStack()` 返回的是**另一个对象**（`PoseStack`）；`applyModelViewMatrix()` 的字节码是 `new Matrix4f(modelViewStack.last().pose())` 然后赋给那个字段 —— 也就是说**栈顶与字段是两个对象，`applyModelViewMatrix()` 才是把栈顶发布进字段的那一步**
    - 现有恢复（`RenderStateSnapshot.restore()` 的 `restoreModelViewMatrix` 分支）**两步都做了**：先 `RenderSystem.getModelViewStack().last().pose().set(modelView)` 原地写栈顶，再 `RenderSystem.applyModelViewMatrix()` —— 后者正好就是把栈顶发布进字段的那一步 ⇒ **它不缺步骤，缺的是那个开关被关掉了**
    - `mvLeak` **只测量、不修复**（修复就是上面那个开关的事；从这里偷偷把它打开 = 改掉用户自己设的开关语义）
- 🩺 启动时新增一行**非默认配置自检**（INFO，只打一次）
  - 遍历 `general` 段全部布尔开关，与默认值不同的打 `[config] non-default: key=value, key=value …`；全部为默认就打 `[config] all defaults`
  - **为什么加它：本轮已经两次因为残留 A/B 开关静默关掉某个修复而白改**
    1. `forceRawGlStateRestore=true`（1.0.9 A/B 残留）在精确恢复**之后**又把强制块跑了一遍，把它刚写回的实测值整个盖掉 ⇒ 1.0.10 / 1.0.11 的精确恢复**在游戏里从未生效**
    2. `restoreModelViewMatrix=false`（1.0.8 A/B 残留）把矩阵恢复整个关掉 ⇒ 正好是本轮要查的「第二遍绘制带着不同变换」的候选成因之一
  - 两次的共同点：**代码看着是对的、日志一句话都不说**，于是整轮功夫花在一个根本没在跑的分支上。开机一行就能消掉这个失效模式
  - 实现上不挑时机：`FMLClientSetupEvent` 先试一次，若此时配置尚未加载（`ForgeConfigSpec$ConfigValue.get()` 会抛，Forge 先查 `spec.isLoaded()`）就什么都不打、标志位不置位，由第一帧的渲染 tick 再试 —— **无论哪条路成功，这一行都只出现一次**
- 📐 API 核对（`javap` 对映射后的 1.20.1 jar，`forge-1.20.1-47.3.0_mapped_official_1.20.1.jar`）
  - `public com.mojang.blaze3d.vertex.PoseStack$Pose last();`、`public org.joml.Matrix4f pose();`、`public org.joml.Matrix4f(org.joml.Matrix4fc);`（拷贝构造）、`public org.joml.Matrix4f set(org.joml.Matrix4fc);` —— 四个都在
  - ⚠️ **1.20.1 里 `Matrix4f` 在 `org.joml` 包，不存在 `com.mojang.math.Matrix4f`**（`javap` 对那个类名直接报「找不到类」）—— 1.16~1.19.2 才是 `com.mojang.math`
  - ⚠️ joml 1.10.5 的 `Matrix4f.m00 … m33` **是包私有字段**（`javap -p` 显示 `float m00;` 无 `public`），包外只能走 `Matrix4fc.get(float[])` / `m00()` 这类公开取值方法
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.13.jar`
- 实测结论（2026-10-16）：`poseLeak` / `mvLeak` 全程为 `0.0`（14/14 行，无泄漏）⇒ 「PoseStack / 模型视图矩阵被第三方污染」这条假设否证。
- 白线归属（2026-10-16 用户实测）：把「泡影之领域」饰品**整个卸下**，白线就**消失**（带着时在）⇒ 白线**与这件饰品相关**；模型**轮廓上那圈白描边**是**原版发光（Glowing）描边**（用户说「不要管」），两者不是同一个现象，别混淆。下一步 1.0.14：用 Mixin 探针统计「每帧有没有人重绘本地玩家」，核实 FantasyEnding 是否在 YSM 路径上把玩家实体又画了一遍。

### 1.0.12
- 🔴 修复**死代码**：`RenderStateSnapshot.restore()` 里「精确恢复」与「强制 vanilla 默认值」原来会**依次都跑**（`if (exactGlStateRestore) restoreExactGlState();` 后面又无条件跟一句 `restoreVanillaRenderState();`）
  - 后果：只要 `general/forceRawGlStateRestore` 被留在 `true`（用户实例 `config/ysm_render_compat-client.toml` 里就带着 1.0.9 那次 A/B 的遗留 `true`），强制块就把 `depth test on / blend on` 写在精确恢复**之后**，把它刚写回的实测值整个盖掉 ⇒ **1.0.10 / 1.0.11 的精确恢复在游戏里从未生效**
  - 证据（用户实机日志 27/27 行）：`in: glDepthTest=false glBlend=false`，而 `out2` 恒为 `glDepthTest=true glBlend=true` —— `out2 == in` 这条判据**一次都没成立**
  - 现在改成**互斥**：`if (exactGlStateRestore) 精确恢复; else if (forceRawGlStateRestore) 强制恢复;` ⇒ 两者**永不叠加**（强制块只在精确恢复关闭时才有意义）
- ⚙️ 新增两个配置（`general` 段，**默认都 `true`**，游戏内改完即时生效、**不用重启**，方便 A/B）
  - `general/preFlushBeforeReplay` —— 闸住 `renderEffects()` 里「重放前那次预刷」（`mc.renderBuffers().bufferSource().endBatch()`）。**关掉 = 完全不预刷**，改由第三方渲染器自己结尾那次 flush 去刷（诊断用；重放之后那次无条件 `endBatch()` 照旧执行，不会有几何卡在缓冲里）
  - `general/flushWithDepthTest` —— 在**预刷之前**把深度状态写正（**只在 `preFlushBeforeReplay` 为 `true` 时有意义**）：先原生 `GL11.glEnable(GL_DEPTH_TEST)` / `GL11.glDepthMask(true)`，再 `GlStateManager._enableDepthTest()` / `_depthMask(true)` 同步缓存。**顺序不能反** —— 原生调用必然落到驱动，而 `_*` 在缓存相等时会跳过自己的 GL 调用，缓存若以为「深度测试已经开着」就会把这步修掉。这里**只动深度测试与深度写入，不动混合 / 剔除**
- 🔬 新主假设（本轮要证伪/证实的那条）：**预刷发生在深度测试关闭的状态下**
  - 入场实测 `glDepthTest=false`（27/27 行完全一致），而此刻 **YSM 的模型几何还挂在全局 buffer 里** ⇒ 这次预刷把玩家模型**在无深度测试下**光栅化，部件互相覆盖 ⇒ 沿部件边界出现点状 / 虚线状伪影（用户报的现象）
  - 1.0.6 是第三方渲染器自己刷、1.0.7+ 是我们刷，**两次都是深度测试关着的** ⇒ 这解释了为什么两个方向都没修好
- 📋 日志：`[state]` 行的 `in:` 段末尾**追加** `snapDepthTest={} snapBlend={}`（取快照**自己存的字段值**，无快照时打 `null`）
  - 用途：判定 `capture()` 抓到的值与实时读数是否一致 —— 若两者不符，说明精确恢复写回去的不是日志里那个「入场状态」
  - **只在 `in:` 段加**，`out1` / `out2` 两段字段一字不动 ⇒ `out2 == in` 这条现成判据（按字段名比对）不受影响
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.12.jar`

### 1.0.11
- 🔴 修复（根因，1.0.10 没修好的原因）：**快照改用它和日志侧同一个 GL 查询 API**（`GL11.glGetBoolean`）
  - 1.0.10 里 `RenderStateSnapshot.capture()` 用 `GL11.glIsEnabled(GL_DEPTH_TEST)` / `glIsEnabled(GL_BLEND)` / `glIsEnabled(GL_CULL_FACE)` 读，而日志侧的 `glDepthTest()` / `glBlend()` / `glCull()` 用 `GL11.glGetBoolean(...)` 读 —— 同一时刻两个 API 给出**相反**的答案，且 `glIsEnabled` 读出的是**字段默认值 `true`**（34/34 行日志全中：`in: glDepthTest=false` 而恢复之后 `out2: glDepthTest=true`）。也就是说 1.0.10 的"精确恢复"把**错值**写了回去，方向仍然是错的
  - 现在 `capture()` 的 `glDepthTest` / `glBlend` / `glCull` 全部改用与日志侧**同一个** `GL11.glGetBoolean(...)`
  - `[state]` 行**同时打印两种读法做对照**：`glDepthTest={} (isEnabled={}) glBlend={} (isEnabled={})`，`in` / `out1` / `out2` 三段都有 ⇒ 下次日志可以直接看到两个 API 是否一致（既是证据也是回归判据：正常情况下每段括号内外的值都应相等）
- 🔴 修复（顺手，下一个嫌疑）：把 `renderEffects()` 末尾那次主缓冲 `endBatch()` 移到**恢复状态之前**
  - 原顺序是 `logStateExit1() → restore() → logStateExit2() → endBatch()`，而 `endBatch()` 刷缓冲自己会重绑 shader / sampler 纹理 ⇒ 恢复之后状态又被动了一次，**我们交给 YSM 的最后一步并不是恢复**，`out2` 也就不能代表交还的状态
  - 新顺序：`endBatch() → logStateExit1() → restore() → logStateExit2() → 立刻返回`（`logStateExit1` / `logStateExit2` 相对恢复点的位置不变）
  - `renderSingleCurioItem` 的 `finally` 里那次 `restore()` **保持不动**（它服务的是同帧后续光环）
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.11.jar`

### 1.0.10
- 🔴 关键修复：重放**前后**改为**精确恢复入场时实测的真·GL 状态**（深度测试 / 深度函数 / 深度写入 / 混合 + 四个混合因子 / 剔除 + 剔除面）
  - 做法：进入重放时用原生 LWJGL 直读驱动真值（`GL11.glIsEnabled` / `glGetInteger` / `glGetBoolean`），退出时**先**用原生 `GL11` / `GL14` 无条件把真值写回，**再**用 `GlStateManager._*` 把缓存同步到同一组值
  - **不再无条件强制 vanilla 默认值**。`[state]` 日志（111/111 次重放）实测入场状态是 `glDepthTest=false` / `glBlend=false`，与默认值（true/true）**正好相反** ⇒ 1.0.7 / 1.0.8 / 1.0.9 每次都把 YSM 自己设的状态改成了另一个状态，**方向就错了**（1.0.6 则是被 `DomainOfFadeRenderer` 结尾的 `disableDepthTest()` / `disableBlend()` 泄漏成 false/false，同样不是"原样还回去"）。正确做法不是"猜一个正确状态"，而是**入场实测、出口原样写回**（状态透明）
  - 覆盖：深度测试 / 深度函数 / 深度写入 / 混合 / 混合因子（srcRGB、dstRGB、srcAlpha、dstAlpha）/ 剔除 / 剔除面
  - 新增配置 `general/exactGlStateRestore`（默认 `true`）控制上面这套精确恢复
- `general/forceRawGlStateRestore` **默认值改为 `false`**（1.0.9 时是 `true`）。它现在是纯粹的「**强制一套 vanilla 默认值**」开关（depth test on / depthFunc 515 / depthMask true / blend on / blendFuncSeparate(770,771,1,771) / cull on / colorMask 全 true），**只在 A/B 对照时打开**
  - 原先**无条件执行**的那 5 句 `RenderSystem.enableDepthTest()` / `depthMask(true)` / `enableBlend()` / `defaultBlendFunc()` / `enableCull()` 现在收进本开关里（默认关闭 ⇒ 默认不再强制这些值）
  - 它开启时仍然在**精确恢复之后**执行，语义不变
- `general/logRenderState` 扩展
  - `in` / `out` 两侧现在额外打印**混合因子**：`blendSrc=` `blendDst=`（取 srcRGB / dstRGB 两位）
  - 现在**同时打印两个采样点**：`out1`（重放刚结束、**恢复前**）与 `out2`（**恢复后**）
  - ⇒ 机器判据：**`out2` 必须与 `in` 完全一致**（这就是这一版修好的判据；不一致 = 精确恢复没生效）
  - 每秒那行字段顺序：`calls/s=` `frames/s=` `calls/frame=` `in: …` `-> out1: …` `-> out2: …`，每侧都是 `shader= tex0= tex1= glDepthFunc= glDepthMask= glDepthTest= glBlend= blendSrc= blendDst= glCull=`
- API 核对（`javap` 对映射后的 1.20.1 jar / `lwjgl-opengl-3.3.1.jar`）
  - `GL11.glIsEnabled(int)` 存在，直接用于布尔状态读取
  - ⚠️ 四个混合因子常量（`GL_BLEND_SRC_RGB=32969` / `GL_BLEND_DST_RGB=32968` / `GL_BLEND_SRC_ALPHA=32971` / `GL_BLEND_DST_ALPHA=32970`）是 GL 1.4 状态，LWJGL 3 里它们在 **`GL14`** 而不是 `GL11`
  - ⚠️ 1.20.1 的 `GlStateManager` **没有**剔除面（`GL_CULL_FACE_MODE`）的缓存 setter：有 `_enableCull` / `_disableCull`，但没有 `_cullFace`，`CullState` 里也只有那个 `BooleanState` ⇒ 剔除面只写原生 `GL11.glCullFace` 即可（没有缓存可脱钩）
- 构建产物路径改 `build/libs/ysm_render_compat-1.0.10.jar`

### 1.0.9
- 新增 `general/forceRawGlStateRestore`（默认 `true`）—— 针对「第三方渲染器直接写 GL、绕过 `GlStateManager` 缓存」这一类问题
  - 现象：外部渲染器直接调 `GL11.glDepthFunc(513)` / `GL11.glDepthMask(false)`，`GlStateManager` 缓存里的值（515 / true）就与显卡上的真值脱钩；之后所有走缓存的 setter 都认为「已经是这个值」而**跳过真正的 GL 调用**，于是泄漏的状态活了下来
  - 打开后按顺序做两件事：① 用原生 `org.lwjgl.opengl.GL11` 无条件把真·GL 状态写回；② 再调 `GlStateManager._*` 同值 setter 把缓存同步回真值
  - ⚠️ 经 `javap` 核对映射后的 1.20.1 jar：`GlStateManager` 的 `_` 前缀方法**就是带缓存的那一套**（`RenderSystem.enableDepthTest()` 只是转发到 `GlStateManager._enableDepthTest()`；1.20.1 已经没有非 `_` 的公开 setter），且 `_depthFunc`/`_depthMask`/`_blendFuncSeparate`/`_colorMask` 在缓存值相等时会**跳过 GL 调用**。所以单靠 `_*` 无法修复脱钩，真正起作用的是第 ① 步的原生写
  - 覆盖：深度测试 / 深度函数 / 深度写入 / 混合 / 混合函数 / 剔除 / 颜色掩码。1.0.7 的恢复**仍然无条件执行**，语义不变；关掉本项即可做 A/B 对照
- 新增诊断开关 `general/hideDomainGeometry`（默认 `false`）—— 把泡影之领域的几何体推到镜头外，用来分离「几何体」与「副作用」
  - 调用该渲染器前把 PoseStack 平移 `(0, 4096, 0)`，几何体整个落到视锥外；**它的状态改动与刷缓冲完全照旧**
  - 判据：白线**仍在** ⇒ 成因是「调用它的副作用」；白线**消失** ⇒ 成因是「它画出来的几何体」
  - 只影响 `the_domain_of_fade` 分支，其它光环不受影响
- `general/logRenderState` 扩展
  - 现在除了 shader 名与 sampler0/1 纹理 id，还打印**真·GL 读数**：`glDepthFunc` / `glDepthMask` / `glDepthTest` / `glBlend` / `glCull`（用 `GL11.glGetInteger` / `glGetBoolean` 直读驱动，不受 `GlStateManager` 缓存影响）
  - 新增 `frames/s` 与 `calls/frame`（`calls/frame = calls/s ÷ max(1, frames/s)`，一位小数）；帧数由新增的 `TickEvent.RenderTickEvent`（只计 `Phase.START`）监听器统计
  - 每秒那行字段顺序：`calls/s=` `frames/s=` `calls/frame=` `in: shader= tex0= tex1= glDepthFunc= glDepthMask= glDepthTest= glBlend= glCull=` `-> out: …` 同上一组

### 1.0.8
- 修复（治「模型上沿部件走的细白点线」）：重放光环**前后**恢复 shader / sampler 纹理 / 纹理矩阵 / shader 颜色 / 雾参数 / glint alpha / model-view 矩阵
  - 原因：第三方光环渲染器会把几何刷进全局 bufferSource，刷的时候会重绑 shader 与 sampler 纹理；而 YSM 是「预先设好状态再自己画」的方式渲染模型的，这些绑定泄漏会污染 YSM 后续的绘制
  - 抓取点必须在预刷 `endBatch()` **之前** —— 预刷本身也会重绑 shader / 纹理
  - 恢复开关 `general/restoreShaderAndTextures`（默认 `true`）、`general/restoreModelViewMatrix`（默认 `true`），可单独关掉做 A/B 对照
  - 1.0.7 的深度测试 / 深度写入 / 混合 / 剔除恢复**保持无条件执行**，不受上面两个开关影响
- 新增诊断开关 `general/logRenderState`（默认 `false`）
  - 开启后每秒打印一行 `[state] calls/s=… in: shader=… tex0=… tex1=… -> out: shader=… tex0=… tex1=…`
  - `in` = 进入重放（抓快照）时的 shader 名与 sampler0/1 纹理 id，`out` = 重放结束（恢复前）的同三项 ⇒ 用来证实/否证「状态泄漏」
  - 默认 `false` = 完全不产生日志

### 1.0.7
- 修复：FantasyEnding 泡影之领域的渲染器会把「关闭深度测试 / 关闭混合」的状态泄漏给后续绘制，导致模型上出现沿部件走的细白线 / 虚线
  - 现在重放光环前先刷新主缓冲区，重放结束后恢复渲染状态（深度测试 / 深度写入 / 混合 / 剔除），一个光环漏状态不会影响同帧后面的其它光环
- 新增实验性配置 `general/useVanillaModelSpace`（默认 `false`）
  - 打开后按原版坐标系重放光环：补上原版的 `scale(-1,-1,1)` + `translate(0,-1.501,0)`
  - 此时各光环的位置 / 旋转偏移应全部设为 `0`（`0` = 与原版完全一致）
  - 默认 `false` = 旧行为，现有偏移量的含义不变

### 1.0.6
- 新增**大小（scale）配置**：6 种光环各自可独立调节渲染大小
- 默认 `1.0`（原始大小），可调范围 `0.1` ~ `10.0`，`2.0` = 两倍大
- 缩放应用于位置偏移与旋转**之后**，因此原有的 X/Y/Z 偏移量含义不变
- 需要重启游戏生效（或在游戏内 Mods 配置界面修改）

### 1.0.5
- 新增 **FantasyEnding** `the_domain_of_fade`（梦幻终焉·凋零之域）渲染支持
- 新增通用 Curios API 反射检测机制，不依赖 Goety 的 `CuriosFinder`
  - 通过 `CuriosApi.getCuriosInventory()` + `ICuriosItemHandler.isEquipped()` / `findFirstCurio()` 检测
  - Goety 可用时优先使用 `CuriosFinder`（更高鲁棒性），否则回退到通用 API
- Mod 依赖重构：
  - YSM 改为**强制依赖**（`mandatory=true`）
  - GoetyRevelation 保持可选
  - 新增 FantasyEnding 可选依赖
- 验证 FantasyEnding `2.7.15` ~ `2.7.20` 兼容性（两版本 `ICurioRenderer.render()` 签名完全一致）
- 包路径变化不影响兼容性（2.7.15 `com.mega.uom.render.curios` → 2.7.20 `com.mega.uom.client.render.curios`）

### 1.0.4
- 扩展 GoetyRevelation 兼容范围：`[2.3,)` → `[2.2,)`，现在支持 **2.2.6fix** ~ 2.3.3fix(1)
- 验证 Goety `2.5.35.1` + GoetyRevelation `2.2.6fix`（内嵌 RevelationFix `3.7.4`）兼容性
- 所有反射调用签名在旧版中完全一致，无需代码改动
- Goety 2.5.35.1 无 `unholy_hat_halo` 物品，该功能自动跳过（不崩溃）
- GoetyRevelation 2.2.x 无需 EndingLibrary

### 1.0.3
- 新增 `unholy_hat_halo`（Goety 光环变体）渲染支持
- 每种光环独立的 `enabled` 开关，可在配置中单独关闭
- 修复 Curios 物品隔离问题（不再误渲染不洁长袍等无关物品）

### 1.0.2
- 新增 `unholy_hat`（Goety 不洁之帽）渲染支持
- 每种光环独立 X/Y/Z 位置偏移和旋转角度配置
- 修复 `OdamaneHaloLayer` 不显示问题（`endBatch()` 缓冲区刷新）

### 1.0.1
- 新增 `halo_of_the_end`（终末之环）渲染支持
- 修复光环位置在脚下而非头顶的问题（`setupAnim()` 头部旋转跟踪）

### 1.0.0
- 初始版本：支持 `ascension_halo` 和 `broken_halo` 渲染

## 常见问题 (FAQ)

### 安装 & 使用

**Q: 下载后是压缩包，怎么安装？**
A: 从 GitHub Releases 下载 `.jar` 文件，直接放入 `mods/` 文件夹即可。不要解压。如果浏览器自动改名为 `.zip`，改回 `.jar`。

**Q: 客户端还是服务端？联机需要大家都装吗？**
A: 纯客户端 Mod，**只需自己安装**，服务器和其他玩家不需要装。只有你自己能看到光环效果。

**Q: GitHub 链接进不去？**
A: GitHub 在国内可能需要加速器/魔法上网。Release 页面地址：`https://github.com/dgyjh02804/ysm_render_compat/releases`

**Q: 可以用在整合包（落幕曲/勇者之章等）里吗？**
A: 可以，直接放进整合包的 `mods/` 文件夹。如果整合包用的启示录版本较老（2.2.x），用本 Mod 1.0.4+（兼容 2.2.6fix 起）。

### 兼容性

**Q: 支持哪些光环 Mod？**
A: 目前已支持：
- GoetyRevelation（启示录）：Ascension Halo（晋升之环）、Broken Halo（破碎之环）、Halo of the End（终末之环）
- Goety（诡厄巫法）：Unholy Hat（不洁圣冠）、Unholy Hat Halo（不洁圣冠光环变体）
- FantasyEnding（梦幻终焉）：The Domain of Fade（泡影之领域）

所有 Mod 均为**可选依赖**，装了就渲染，没装就跳过，不会崩溃。

**Q: 能和灾厄酒狐 / 拔刀剑 / TACZ 等其他 Mod 一起用吗？**
A: 可以。本 Mod 只在 YSM 渲染流程末尾插入光环渲染，不修改其他 Mod 的代码，不会冲突。

**Q: 支持哪些 Minecraft 版本？**
A: 仅 Minecraft **1.20.1 Forge**。

### 光环不显示

**Q: 光环没显示出来，怎么办？**
A: 按以下步骤排查：
1. 确保 YSM 已加载且模型已应用
2. 确保对应光环 Mod 已安装且物品已装备
3. 进配置确认该光环的 `enabled` 为 `true`
4. 如果还不行，私发运行环境（mods 列表 + 版本号）给作者排查

**Q: 装了之后不生效/报错？**
A: 先尝试**升级所有相关 Mod 到最新版**（Goety、GoetyRevelation、YSM、本 Mod）。大多数 "不生效" 问题是版本过旧导致的。

### 配置

**Q: 如何单独隐藏某个光环？**
A: 进游戏 → Mods → 找到 YSM 渲染兼容 → Config → 把不想显示的光环的 `enabled` 改为 `false`。比如只想看终末之环，把 `ascension_halo`、`broken_halo`、`unholy_hat` 等关掉即可。

**Q: 光环位置偏了/反了/歪了怎么办？**
A: 每种光环都可以独立调整 X/Y/Z 位置偏移和 X/Y/Z 旋转角度，在配置界面直接改数值即可实时生效。

**Q: 光环变紫色/材质不对？**
A: 检查是否有资源包/材质包修改了光环贴图，本 Mod 不修改光环本身的纹理。

### 技术

**Q: 实现原理是什么？**
A: 通过 Forge `RenderLivingEvent.Post` 事件在 YSM 渲染完成后，用反射调用原版 `PlayerRenderer` 的光环渲染层。详见上方「技术架构」部分。

## 作者

dgyjh02804

## 许可证

MIT License — 可自由使用、修改、分发。

## 致谢

- YSM (Yes Steve Model) 团队
- Goety / GoetyRevelation 团队
- RevelationFix 团队

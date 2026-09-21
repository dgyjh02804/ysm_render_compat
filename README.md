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

构建产物：`build/libs/ysm_render_compat-1.0.6.jar`

## 使用

将以下 Mod 放入 Minecraft 1.20.1 Forge 的 `mods/` 文件夹：

1. **YSM** (Yes Steve Model) — 必需，支持 `2.6.5`
2. **ysm_render_compat**（本 Mod）
3. **Curios** — 必需，支持 `5.14.1`
4. **Goety** — 可选，GoetyRevelation 的前置，支持 `2.5.35.1` ~ `2.5.55.4`
5. **GoetyRevelation** — 可选，支持 `2.2.6fix` ~ `2.3.3fix(1)`
6. **FantasyEnding** — 可选，支持 `2.7.15` ~ `2.7.20`
7. 其他前置：Patchouli；GoetyRevelation 2.3.x 还需 EndingLibrary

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
- Curios 物品不再通过 `CuriosLayer` 批量渲染（会带上无关物品）。本 Mod 改为通过反射直接调用 `CuriosFinder.findCurio()`（Goety）或 `ICuriosItemHandler.findFirstCurio()`（通用 Curios API）获取物品的 `ItemStack`、`CuriosRendererRegistry.getRenderer()` 获取 `ICurioRenderer`、构建 `SlotContext` 后调用 `ICurioRenderer.render()`，确保**仅目标光环的 ICurioRenderer 被调用**，完全隔离不洁长袍等其他 Curios 物品。
- 通用 Curios 检测机制使本 Mod 无需依赖特定 Mod 的工具类：任何通过 Curios API 注册的物品均可检测和渲染。

**Buffer 刷新：** `OdamaneHaloLayer.render()` 创建独立 BufferSource 渲染光环几何体，但在非 shader / 非特效路径下不调用 `endBatch()`。兼容层在所有图层渲染完成后显式调用 `mc.renderBuffers().bufferSource().endBatch()` 提交缓冲区，确保终末之环可见。

## 更新日志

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

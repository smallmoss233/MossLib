# MossLib

![mosslib_log.png](Promotion/mosslib_log.png)

## 介绍

**MossLib** -- 我主开发模组所依赖的前置 API，目前由 [**DMN（DOCTOR M-Next）**](https://github.com/smallmoss233/DOCTOR-M-Next) 与 [**Ghostrunner**](https://github.com/smallmoss233/Ghostrunner) 使用。

## **MossLib能做什么？**

| 模块 | 源码 | 一句话 |
| --- | --- | --- |
| AutoRegister | [api/AutoRegister.java](src/main/java/mosslib/core/api/AutoRegister.java) | 声明式注册：物品 / 方块 / 方块实体 / 实体 / 音效，字段即注册 |
| CommandApi | [api/CommandApi.java](src/main/java/mosslib/core/api/CommandApi.java) | 简化指令注册 |
| PayloadRegistrar / ServerHandlers | [api/PayloadRegistrar.java](src/main/java/mosslib/core/api/PayloadRegistrar.java) · [api/ServerHandlers.java](src/main/java/mosslib/core/api/ServerHandlers.java) | 网络发包的简化封装 |
| MossLibCodec | [api/MossLibCodec.java](src/main/java/mosslib/core/api/MossLibCodec.java) | 简化 Codec 的写法 |
| 基岩版模型兼容层 | [bedrock/main](src/main/java/mosslib/core/bedrock) · [bedrock/client](src/client/java/mosslib/core/bedrock) | 在 Java 版 MC 上直接跑基岩版模型格式，包括动画 |
| 动态维度 | [dimension](src/main/java/mosslib/core/dimension) | 运行时创建 / 卸载 / 闲置回收 / 持久化清单 |
| 工具栏提示 | [ShiftTooltipInvoker](src/main/java/mosslib/util/tooltip/ShiftTooltipInvoker.java) · [TooltipHelper](src/main/java/mosslib/util/tooltip/TooltipHelper.java) | 按 Shift 看详情 + 语言文件 `*` 自动换行 |

所有示例代码均来自 **DOCTOR M-Next** / **Ghostrunner** 的真实生产代码，想知道更完整的调用姿势，直接上仓库翻源码！

---

## **怎么才能使用MossLib？**

走正常途径拉取 Maven 仓库即可。在 `build.gradle` 中加入：

```gradle
// 仓库链接
repositories {
    maven { url = "https://smallmoss233.github.io/maven" }
}

// 声明拉取
dependencies {
    // MossLib
    implementation "io.github.smallmoss233:mosslib:${project.mosslib_version}"
}
```

然后在 `gradle.properties` 中添加 `mosslib_version` 声明要拉取的版本，例如：

```properties
mosslib_version=1.0.0
```

如果不是你想要的版本，可以在[Maven仓库](https://smallmoss233.github.io/maven)里查找你需要的版本！

---

## **它们是怎么用的？**

### 🔧 AutoRegister

**AutoRegister 都能注册什么？**

- `AutoRegister.item(...)` —— 注册物品，批量入口 `AutoRegister.items(类.class)`
- `AutoRegister.block(...)` —— 注册方块（默认自动生成 BlockItem），批量入口 `AutoRegister.blocksWithItems(类.class)`
- `AutoRegister.blockEntity(...)` —— 注册方块实体类型，批量入口 `AutoRegister.blockEntities(类.class)`
- `AutoRegister.entity(...)` —— 注册实体类型，批量入口 `AutoRegister.entities(类.class)`
- `AutoRegister.sound(...)` —— 注册音效，批量入口 `AutoRegister.sounds(类.class)`
- 不想生成 BlockItem 的方块（比如 TARDIS 外门）标注 `@AutoRegister.NoItem` 即可跳过
- 以上都不够用？`AutoRegister.of / create / registerAll` 是适配**任意 vanilla 注册表**的泛型核心，新类型两行接入（源码 javadoc 里有现成例子）
- 注册类里还可以写 `static void postRegister()` 钩子——该类注册完成后自动触发一次，收尾逻辑的好去处

**物品注册类的写法**

<details>
<summary><b>点开查看 DMItems</b></summary>

```java
package doctor_m.register;

import doctor_m.item.StattenheimRemoteItem;
import doctor_m.item.TardisSpawnerItem;
import mosslib.core.api.AutoRegister;
import net.minecraft.world.item.Item;

public final class DMItems {

    private DMItems() {}

    public static final Item TARDIS_SPAWNER = AutoRegister.item("doctor_m", "tardis_spawner",
            props -> new TardisSpawnerItem(props.stacksTo(1))
    );

    public static final Item STATTENHEIM_REMOTE = AutoRegister.item("doctor_m", "stattenheim_remote",
            props -> new StattenheimRemoteItem(props.stacksTo(1))
    );

    public static void register() {
        AutoRegister.items(DMItems.class);
    }
}
```

</details>

**方块注册类的写法**（顺便看看 `@AutoRegister.NoItem` 是怎么用的！）

<details>
<summary><b>点开查看 DMBlocks</b></summary>

```java
package doctor_m.register;

import doctor_m.block.TardisConsoleBlock;
import doctor_m.block.TardisExteriorBlock;
import doctor_m.block.TardisInteriorDoorBlock;
import mosslib.core.api.AutoRegister;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;

public final class DMBlocks {

    private DMBlocks() {}

    /** 外门：不生成 BlockItem，由 TardisSpawnerItem 统一生成。 */
    @AutoRegister.NoItem
    public static final Block TARDIS_EXTERIOR = AutoRegister.block("doctor_m", "tardis_exterior",
            props -> new TardisExteriorBlock(
                    props.mapColor(MapColor.METAL)
                            .strength(3.0f, 6.0f)
                            .sound(SoundType.METAL)
                            .noOcclusion()
                            .lightLevel(s -> s.getValue(TardisExteriorBlock.OPEN) ? 7 : 0)
            )
    );

    /** 内门：允许玩家手动放置（在 TARDIS 维度内自动成为备用门）。 */
    public static final Block TARDIS_INTERIOR_DOOR = AutoRegister.block("doctor_m", "tardis_interior_door",
            props -> new TardisInteriorDoorBlock(
                    props.mapColor(MapColor.METAL)
                            .strength(3.0f, 6.0f)
                            .sound(SoundType.METAL)
                            .noOcclusion()
                            .lightLevel(s -> s.getValue(TardisInteriorDoorBlock.OPEN) ? 7 : 0)
            )
    );

    /** 控制台：单方块，走 AutoRegister 工厂。 */
    public static final TardisConsoleBlock TARDIS_CONSOLE = (TardisConsoleBlock)
            AutoRegister.block("doctor_m", "tardis_console",
                    props -> new TardisConsoleBlock(
                            props.mapColor(MapColor.METAL)
                                    .strength(2.0f, 6.0f)
                                    .sound(SoundType.METAL)
                                    .noOcclusion()
                    )
            );

    public static void register() {
        AutoRegister.blocksWithItems(DMBlocks.class);
    }
}
```

</details>

**方块实体和实体注册类的写法**

<details>
<summary><b>点开查看 DMBlockEntities / DMEntityTypes</b></summary>

```java
package doctor_m.register;

import doctor_m.block.entity.TardisConsoleBlockEntity;
import doctor_m.block.entity.TardisDoorBlockEntity;
import mosslib.core.api.AutoRegister;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.Set;

public final class DMBlockEntities {

    private DMBlockEntities() {}

    public static final BlockEntityType<TardisDoorBlockEntity> TARDIS_DOOR =
            AutoRegister.blockEntity("doctor_m", "tardis_door",
                    new BlockEntityType<>(
                            TardisDoorBlockEntity::new,
                            Set.of(DMBlocks.TARDIS_EXTERIOR, DMBlocks.TARDIS_INTERIOR_DOOR)
                    ));

    public static final BlockEntityType<TardisConsoleBlockEntity> TARDIS_CONSOLE =
            AutoRegister.blockEntity("doctor_m", "tardis_console",
                    new BlockEntityType<>(
                            TardisConsoleBlockEntity::new,
                            Set.of(DMBlocks.TARDIS_CONSOLE)
                    ));

    public static void register() {
        AutoRegister.blockEntities(DMBlockEntities.class);
    }
}
```

```java
package doctor_m.register;

import doctor_m.tardis.console.control.ConsoleControlEntity;
import mosslib.core.api.AutoRegister;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class DMEntityTypes {

    private DMEntityTypes() {}

    /**
     * 控件实体：不渲染、不可推、不可伤，仅作为"骨骼锚点"服务交互。
     *
     * <p>sized(0.1f, 0.1f) 只是初始尺寸——运行时
     * ConsoleControlEntity.applyBounds 会把碰撞箱改成布局算出的 AABB。
     */
    public static final EntityType<ConsoleControlEntity> CONSOLE_CONTROL = AutoRegister.entity("doctor_m", "console_control", EntityType.Builder
            .<ConsoleControlEntity>of(
                    (type, level) -> new ConsoleControlEntity(type, level),
                    MobCategory.MISC)
            .sized(0.1f, 0.1f)
            .noSummon() // 不允许 /summon
            .fireImmune() // 不受火焰伤害
            .build(ResourceKey.create(
                    Registries.ENTITY_TYPE,
                    Identifier.fromNamespaceAndPath("doctor_m", "console_control"))));

    public static void register() {
        AutoRegister.entities(DMEntityTypes.class);
    }
}
```

</details>

### 🧱 基岩版模型兼容层

**管线怎么用？**（摘自 DOCTOR M-Next 的 TARDIS 门渲染器，去掉了门 / 传送相关的业务逻辑）

几何、贴图、动画都是资源包里的基岩版 JSON，ID 由调用方决定；渲染分三步——解析模型、采样动画、提交绘制，对应 [BedrockRenderPipeline](src/client/java/mosslib/core/render/BedrockRenderPipeline.java) 的三个静态方法：

<details>
<summary><b>点开查看三步渲染示例</b></summary>

```java
// 外观配置给出的三个 ID：geo.json / 贴图 / animation JSON
TardisAsset.Bedrock b = ...;

// 1) 解析模型：几何 + 贴图 → BedrockModelRef（内部缓存；返回 null 说明资源还没就绪，这一帧跳过即可）
BedrockModelRef ref = BedrockRenderPipeline.resolve(b.geometry(), b.texture());
if (ref == null) return;

// 2) 采样动画：按名字取动画在某一时刻的姿态（没有该动画时退化为静态模型）
String animName = state.open ? b.openAnimation() : b.closeAnimation();
BedrockRenderPipeline.SampledAnim sa =
        BedrockRenderPipeline.sample(b.animation(), animName, state.animElapsedSec);

// 3) 提交绘制：一次调用完成旋转 / 偏移 / 缩放 / 光照 / 渲染类型 / 透明度
RenderType rt = state.fadeAlpha < 0.999f
        ? RenderTypes.translucentMovingBlock()   // 淡出时切半透明
        : RenderTypes.cutoutMovingBlock();
BedrockRenderPipeline.render(
        poseStack, collector, ref,
        sa.anim(), sa.time(),                      // 采样到的动画与时间点
        state.facing, Direction.NORTH,             // 方块实际朝向 → 模型基准朝向（模型在 Blockbench 里朝北做）
        b.offset().x, b.offset().y, b.offset().z, // 模型偏移
        b.scale(),                                 // 整体缩放
        state.lightCoords,                         // 打包光照
        rt,
        state.fadeAlpha);                          // 透明度，1 = 不透明
```

</details>

需要逐骨骼摆姿势（比如控制台的拉杆）？`render` 还有一个带 `BoneOverride` 的重载，可以按骨骼名覆盖旋转 / 偏移 / 缩放。

### 🌍 动态维度

**怎么接一套动态维度？**（摘自 DOCTOR M-Next 的 `TardisDimensions`，`inUse` 只留了一臂）

mosslib 只管"动态维度"这个机制——恢复、卸载、生命周期都由 `DynamicDimensionManager` 自己挂；你的维度长什么样、叫什么、什么时候算"还在用"，在你的 mod 里说了算。接一套只需要四样东西，然后在一个地方调 `getOrCreate`：

<details>
<summary><b>点开查看完整接入示例</b></summary>

```java
// 1) 清单文件 ID：老存档的维度清单就存在这个名字下。
//    发布后别改——改了现有服务器会"失忆"（数据还在磁盘，只是启动时不再恢复）
public static final Identifier REGISTRY_ID =
        Identifier.fromNamespaceAndPath("doctor_m", "dynamic_dimensions");

// 维度类型 + 群系都来自数据包，这里只拿 ResourceKey
public static final ResourceKey<DimensionType> TARDIS_TYPE =
        ResourceKey.create(Registries.DIMENSION_TYPE, Identifier.fromNamespaceAndPath("doctor_m", "tardis"));
public static final ResourceKey<Biome> TARDIS_BIOME =
        ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("doctor_m", "tardis"));

// 2) 模板：查 Holder → 空 FlatLevelSource，每台 TARDIS 一个虚空世界
private static LevelStem buildStem(MinecraftServer server) {
    var registries = server.registryAccess();
    Holder<DimensionType> dimType = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(TARDIS_TYPE);
    Holder<Biome> biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(TARDIS_BIOME);
    return new LevelStem(dimType,
            new FlatLevelSource(new FlatLevelGeneratorSettings(Optional.empty(), biome, List.of())));
}

// 3) 管理器 = 清单 ID + 模板；inUse 是保留谓词：true = 这轮不卸载
//    只对"空了 5 分钟"的维度提问，查自己注册表的开销完全不敏感
public static final DynamicDimensionManager MANAGER =
        new DynamicDimensionManager(REGISTRY_ID, TardisDimensions::buildStem)
                .inUse((server, key) -> {                       // key = 该维度的 ResourceKey<Level>
                    UUID id = TardisManager.tardisIdFromDimension(key);
                    TardisData data = id == null ? null : TardisManager.get(server, id);
                    return data != null && data.state().isFlightPhase();   // 飞行中 → 保留
                });

// 4) mod init 里显式调一次：构造器自注册生命周期，必须在 init 阶段构造
//    （静态字段初始化天然满足——只要有人在 init 阶段摸到这个类）
public static void init() {}

// 维度 ID 由 UUID 派生：doctor_m:tardis/<uuid>
public static Identifier dimensionIdFor(UUID id) {
    return Identifier.fromNamespaceAndPath("doctor_m", "tardis/" + id);
}

// —— 调用方（任意位置）——
// 真正的入口：第一次访问自动按模板建；被闲置卸载后再进来自动恢复
ServerLevel level = TardisDimensions.MANAGER.getOrCreate(server, TardisDimensions.dimensionIdFor(uuid));
```

</details>

三个动作：

| 方法 | 做什么 | 清单记录 | 存档目录 |
|---|---|---|---|
| `getOrCreate(server, key)` | 没有就按模板建，有就返回 `ServerLevel` | 写入 | — |
| `unload(server, key)`（静态） | 玩家传回主世界，维度移出内存 | **保留**，下次 `getOrCreate` 自动恢复 | 保留 |
| `manager.delete(server, key)` | `unload` + 清单 + 递归删目录 | 移除 | 删除 |

闲置策略：无玩家持续 5 分钟、且 `inUse` 不保留 → 卸载，每 30 秒扫一轮。两条契约值得知道：`inUse` 抛异常按"保留"处理——使用方的谓词炸了不会连累服务器；保留不重新计时——谓词一翻回 false，下一轮（≤30s）就卸。

`TARDIS_TYPE` / `TARDIS_BIOME` 要在数据包里真有对应的 JSON（`data/<namespace>/dimension_type/` 和 `worldgen/biome/`），否则 `getOrThrow` 启动即炸——这是特性不是 bug：模板错了宁可早炸。

调试命令可以用 [DimensionDebug](src/main/java/mosslib/core/dimension/DimensionDebug.java)：`listDynamic`（零磁盘 I/O）/ `saveAll` / `unloadAll`；`listDynamic(server, true)` 会递归统计存档大小，主线程可能卡顿，按需再开。

### 💬 工具栏提示

**它们在物品上可以一起用！**（这个示例来自 Ghostrunner）

<details>
<summary><b>点开查看 appendHoverText 示例</b></summary>

```java
@Override
public void appendHoverText(ItemStack stack,
                            TooltipContext context,
                            TooltipDisplay displayComponent,
                            Consumer<Component> textConsumer,
                            TooltipFlag flag) {
    // TooltipHelper / ShiftTooltipInvoker 仍接收 List，先收集再统一转交
    List<Component> tooltip = new ArrayList<>();

    TooltipHelper.addWrappedTooltip(tooltip,
            Component.translatable("item.ghostrunner.ghostrunner_tag.tip"));

    ShiftTooltipInvoker.addShiftTooltip(tooltip,
            Component.translatable("item.ghostrunner.ghostrunner_tag.detail"));

    tooltip.forEach(textConsumer);
}
```

</details>

- **[ShiftTooltipInvoker](src/main/java/mosslib/util/tooltip/ShiftTooltipInvoker.java)** —— 按住 Shift 查看详情的提示
- **[TooltipHelper](src/main/java/mosslib/util/tooltip/TooltipHelper.java)** —— 语言文件当中遇到 `*` 就自动换行（在代码当中调用该API后仅需在语言文件插入*即可换行）

## **MossLib的开放程度如何？**

MossLib采用MIT协议，如果你只想要MossLib当中的一个模块，也完全允许你移植走它，仅需标注好我（SmallMoss）这个原作者即可！
package mosslib.core.bedrock;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基岩版几何 / 动画的按需缓存（<b>客户端专属</b>）。
 *
 * <h2>线程契约</h2>
 * 查询方法（{@link #geometry} / {@link #animation} / {@link #animations}）
 * 命中缓存时是纯内存读，可在渲染线程调用；<b>未命中时在调用线程同步做磁盘
 * IO + JSON 解析</b>，不得在渲染线程首次触发加载。首帧预热由调用方在资源进入
 * 视距之前用 {@link #preload(Collection, Collection)} 完成。
 *
 * <h2>失败可诊断</h2>
 * 加载失败记录在负缓存（避免每帧重复 IO 与刷日志）与诊断表，可通过
 * {@link #report()} 与 {@link #warmUp(Identifier, Identifier, String...)} 查询。
 * 负缓存的生命周期 = 两次资源重载之间：资源包补上文件后，重载会清空它。
 */
public final class BedrockCache {

    /** logger 名 = 类全名（{@code mosslib.core.bedrock.BedrockCache}），不含模组命名空间。 */
    private static final Logger LOGGER = LoggerFactory.getLogger(BedrockCache.class);

    private BedrockCache() {}

    private static final BedrockAxes BASE_AXES = BedrockAxes.DEFAULT;

    // ============================================================
    // 缓存
    // ============================================================

    private static final Map<Identifier, BedrockGeometryModel> GEOMETRY = new ConcurrentHashMap<>();
    private static final Map<Identifier, Map<String, BedrockAnimationModel.Animation>> ANIMATIONS = new ConcurrentHashMap<>();
    /** 已确认不可用的资源，避免每帧重复读取并重复刷日志。生命周期 = 两次资源重载之间（见类头）。 */
    private static final Set<Identifier> FAILED_GEOMETRY = ConcurrentHashMap.newKeySet();
    private static final Set<Identifier> FAILED_ANIMATION = ConcurrentHashMap.newKeySet();
    /** 两次重载之间累积的解析问题，按资源 ID 归档。 */
    private static final Map<Identifier, String> DIAGNOSTICS = new ConcurrentHashMap<>();

    /**
     * 取几何体。未加载且未被判定为失败时，尝试即时从客户端资源包读取。
     *
     * <p><b>线程契约</b>：命中缓存是纯内存读；miss 会在调用线程同步加载。
     * 渲染线程路径应先用 {@link #preload(Collection, Collection)} 预热。
     *
     * @return 几何体；不可用时返回 {@code null}，调用方应跳过渲染而不是抛异常
     */
    public static BedrockGeometryModel geometry(Identifier id) {
        if (id == null) return null;
        BedrockGeometryModel cached = GEOMETRY.get(id);
        if (cached != null) return cached;
        if (FAILED_GEOMETRY.contains(id)) return null;
        return loadGeometry(id);
    }

    /**
     * 取动画片段。与 {@link #geometry} 同为按需加载（线程契约相同）。
     *
     * <p>命中路径内联（不经过 {@link #animations}）：本方法在渲染热路径上
     * 每帧、每个动画通道调用。
     *
     * @return 动画片段；不存在时返回 {@code null}
     */
    public static BedrockAnimationModel.Animation animation(Identifier id, String animName) {
        if (id == null || animName == null) return null;
        Map<String, BedrockAnimationModel.Animation> map = ANIMATIONS.get(id);
        if (map == null) {
            if (FAILED_ANIMATION.contains(id)) return null;
            map = loadAnimations(id);
        }
        return map == null ? null : map.get(animName);
    }

    /**
     * 取某个动画文件的全部片段；不可用时返回 {@code null}。
     *
     * <p>返回<b>缓存内部引用</b>（不做 {@code Map.copyOf}，避免热路径逐帧拷贝），
     * 视为只读视图，调用方不得修改。
     */
    public static Map<String, BedrockAnimationModel.Animation> animations(Identifier id) {
        if (id == null) return null;
        Map<String, BedrockAnimationModel.Animation> map = ANIMATIONS.get(id);
        if (map != null) return map;
        if (FAILED_ANIMATION.contains(id)) return null;
        return loadAnimations(id);
    }

    /**
     * 批量预热：加载一组几何 / 动画资源并灌入缓存。
     *
     * <p><b>建议在后台线程调用</b>——内部做磁盘 IO + JSON 解析。典型调用时机：
     * 资源重载完成后、对象进入视距之前。
     *
     * <p>与 {@link #warmUp} 的区别：warmUp 面向"检查 + 报告问题"，本方法面向
     * "灌入缓存"，不构造诊断列表。失败资源照常进负缓存，不会重复 IO。
     *
     * <p>并发 miss 可能重复解析同一资源（两个线程同时未命中），结果幂等。
     *
     * @param geometries 要预热的几何体 ID；null 表示跳过
     * @param animations  要预热的动画文件 ID；null 表示跳过
     */
    public static void preload(Collection<Identifier> geometries, Collection<Identifier> animations) {
        if (geometries != null) {
            for (Identifier id : geometries) geometry(id);
        }
        if (animations != null) {
            for (Identifier id : animations) animations(id);
        }
    }

    // ============================================================
    // 加载
    // ============================================================

    private static BedrockGeometryModel loadGeometry(Identifier id) {
        ResourceManager rm = resourceManager();
        if (rm == null) return null; // 资源管理器尚未就绪，下次再试
        JsonObject json = loadJson(rm, id);
        if (json == null) {
            markGeometryFailed(id, "file not found or not valid JSON");
            return null;
        }
        BedrockParser.Diagnostics diag = new BedrockParser.Diagnostics();
        BedrockGeometryModel model = BedrockParser.parseGeometry(json, BASE_AXES, diag);
        if (model == null) {
            markGeometryFailed(id, "parser rejected geometry: " + diag.summary());
            return null;
        }
        if (!diag.isClean()) {
            DIAGNOSTICS.put(id, diag.summary());
            LOGGER.warn("[bedrock] geometry {} parsed with issues: {}", id, diag.summary());
        }
        GEOMETRY.put(id, model);
        return model;
    }

    private static Map<String, BedrockAnimationModel.Animation> loadAnimations(Identifier id) {
        ResourceManager rm = resourceManager();
        if (rm == null) return null;
        JsonObject json = loadJson(rm, id);
        if (json == null) {
            FAILED_ANIMATION.add(id);
            DIAGNOSTICS.put(id, "animation file not found or not valid JSON");
            LOGGER.warn("[bedrock] animation {} not found", id);
            return null;
        }
        BedrockParser.Diagnostics diag = new BedrockParser.Diagnostics();
        Map<String, BedrockAnimationModel.Animation> parsed = BedrockParser.parseAnimations(json, BASE_AXES, diag);
        if (!diag.isClean()) {
            DIAGNOSTICS.put(id, diag.summary());
            LOGGER.warn("[bedrock] animation {} parsed with issues: {}", id, diag.summary());
        }
        if (parsed.isEmpty()) {
            LOGGER.warn("[bedrock] animation {} contains no animations", id);
        }
        ANIMATIONS.put(id, parsed);
        return parsed;
    }

    private static void markGeometryFailed(Identifier id, String reason) {
        FAILED_GEOMETRY.add(id);
        DIAGNOSTICS.put(id, reason);
        LOGGER.warn("[bedrock] geometry {} unavailable: {}", id, reason);
    }

    private static ResourceManager resourceManager() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? null : mc.getResourceManager();
    }

    // ============================================================
    // 诊断
    // ============================================================

    /** 一次加载报告的快照（集合按 toString 排序，便于日志对比）。 */
    public record Report(int geometryCount, int animationCount, Set<Identifier> failedGeometry, Set<Identifier> failedAnimation, Map<Identifier, String> issues) {
        public boolean hasProblems() {
            return !failedGeometry.isEmpty() || !failedAnimation.isEmpty() || !issues.isEmpty();
        }

        public String describe() {
            StringBuilder sb = new StringBuilder();
            sb.append("geometry=").append(geometryCount)
                    .append(" animation=").append(animationCount);
            if (!failedGeometry.isEmpty()) {
                sb.append("\n failed geometry:");
                for (Identifier id : failedGeometry) sb.append("\n  ").append(id);
            }
            if (!failedAnimation.isEmpty()) {
                sb.append("\n failed animation:");
                for (Identifier id : failedAnimation) sb.append("\n  ").append(id);
            }
            if (!issues.isEmpty()) {
                sb.append("\n parsed with issues:");
                for (Map.Entry<Identifier, String> e : issues.entrySet()) {
                    sb.append("\n  ").append(e.getKey()).append(" -> ").append(e.getValue());
                }
            }
            return sb.toString();
        }
    }

    /** 取当前缓存与诊断的快照。 */
    public static Report report() {
        Comparator<Identifier> byStr = Comparator.comparing(Identifier::toString);
        Set<Identifier> fg = new TreeSet<>(byStr);
        fg.addAll(FAILED_GEOMETRY);
        Set<Identifier> fa = new TreeSet<>(byStr);
        fa.addAll(FAILED_ANIMATION);
        return new Report(
                GEOMETRY.size(), ANIMATIONS.size(),
                Collections.unmodifiableSet(fg),
                Collections.unmodifiableSet(fa),
                Collections.unmodifiableMap(new LinkedHashMap<>(DIAGNOSTICS)));
    }

    /**
     * 主动加载一组资源，把问题一次性暴露出来（动画名拼错、几何文件缺失……）。
     *
     * <p>本类不依赖任何模组内容：调用方自行把"外观"拆成几何 / 动画 / 需要的片段名后传入。
     *
     * @param geometry 几何资源；null 表示不检查
     * @param animation 动画资源；null 表示不检查
     * @param clipNames 期望存在于该动画文件中的片段名；可传空
     * @return 问题描述；一切正常时为空
     */
    public static List<String> warmUp(Identifier geometry, Identifier animation, String... clipNames) {
        List<String> problems = new ArrayList<>();
        if (geometry != null && geometry(geometry) == null) {
            problems.add("geometry " + geometry + " unavailable");
        }
        if (animation != null) {
            Map<String, BedrockAnimationModel.Animation> all = animations(animation);
            if (all == null) {
                problems.add("animation " + animation + " unavailable");
            } else if (clipNames != null) {
                for (String name : clipNames) {
                    if (name != null && !name.isEmpty() && !all.containsKey(name)) {
                        problems.add("animation " + animation + " has no clip named '" + name + "'");
                    }
                }
            }
        }
        return problems;
    }

    // ============================================================
    // 重载
    // ============================================================

    /**
     * 注册资源重载监听器。
     *
     * <p>监听器只清空缓存与失败标记；真正的读取推迟到首次请求
     * （或调用方 {@link #preload} 的时机）。
     *
     * <p><b>Fabric ID 由调用方提供</b>：本类是技术库，不自带模组命名空间。
     *
     * @param reloadListenerId 该监听器的 Fabric 全局 ID，非 null
     */
    public static void register(Identifier reloadListenerId) {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return reloadListenerId;
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager rm) {
                        invalidateAll();
                    }
                });
    }

    /** 清空全部缓存。资源重载与调试命令都走这里。 */
    public static void invalidateAll() {
        GEOMETRY.clear();
        ANIMATIONS.clear();
        FAILED_GEOMETRY.clear();
        FAILED_ANIMATION.clear();
        DIAGNOSTICS.clear();
    }

    // ============================================================
    // 工具
    // ============================================================

    private static JsonObject loadJson(ResourceManager rm, Identifier id) {
        Identifier file = Identifier.fromNamespaceAndPath(
                id.getNamespace(), id.getPath() + ".json");
        Optional<Resource> r = rm.getResource(file);
        if (r.isEmpty()) return null;
        try (Reader reader = r.get().openAsReader()) {
            var element = JsonParser.parseReader(reader);
            if (element == null || !element.isJsonObject()) {
                LOGGER.warn("[bedrock] {} is not a JSON object", file);
                return null;
            }
            return element.getAsJsonObject();
        } catch (Exception e) {
            LOGGER.warn("[bedrock] failed to parse {}", file, e);
            return null;
        }
    }
}
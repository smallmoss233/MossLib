package mosslib.core.bedrock;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * 基岩模型的渲染数学：cube / 骨骼旋转、动画采样、UV 旋转。
 *
 * <p>渲染器与包围盒计算（{@link BoundingBox}）共用本类的变换定义。
 *
 * <h2>cube 旋转</h2>
 * JSON 中的 cube {@code rotation} 经导出变换 {@code (x, y, z) → (-x, -y, z)} 存储；
 * 解析期由 {@link BedrockAxes#applyCube} 反变换回内部值，渲染期由
 * {@link #cubeRotationEuler} 按固定 {@code XYZ} 定序（矩阵 {@code Rz·Ry·Rx}）
 * 组合成四元数。两步配套使用。
 */
public final class BedrockRenderMath {

    private BedrockRenderMath() {}

    /**
     * 骨骼旋转四元数，与 cube 使用同一套固定 {@code XYZ} 定序。
     *
     * <p>单轴或整 180° 的旋转对定序不敏感，多轴组合对定序敏感。
     */
    public static Quaternionf boneRotationEuler(Vector3f degrees) {
        return euler(degrees);
    }

    /**
     * cube 旋转四元数，固定 {@code XYZ} 定序。
     *
     * @param degrees 单位为度；须为 {@link BedrockAxes#applyCube} 处理后的内部值，
     *                直接传入原始 JSON 值结果错误
     */
    public static Quaternionf cubeRotationEuler(Vector3f degrees) {
        return euler(degrees);
    }

    /**
     * 三个分量按固定 {@code XYZ} 定序组合成四元数。
     *
     * <p>JOML 中 {@code a.mul(b)} 为 {@code a ← a·b}，故 {@code qz.mul(qy).mul(qx)}
     * 得到 {@code qz·qy·qx}；矩阵从右向左作用，即先 X、再 Y、最后 Z。
     */
    private static Quaternionf euler(Vector3f deg) {
        float rx = (float) Math.toRadians(deg.x());
        float ry = (float) Math.toRadians(deg.y());
        float rz = (float) Math.toRadians(deg.z());
        Quaternionf qx = new Quaternionf().rotationX(rx);
        Quaternionf qy = new Quaternionf().rotationY(ry);
        Quaternionf qz = new Quaternionf().rotationZ(rz);
        return qz.mul(qy).mul(qx); // 矩阵 Rz·Ry·Rx
    }

    // =========================================================
    // 动画采样
    // =========================================================

    /**
     * 关键帧线性采样。
     *
     * <p>前提：{@code keys} 按时间升序（{@link BedrockParser} 保证）。采样时间早于
     * 首帧或晚于末帧时 clamp 到端点关键帧；区间内二分查找相邻两帧做线性插值，不外插。
     *
     * @param keys 关键帧列表；{@code null} 或空表示该通道无动画
     * @param time 采样时间（秒）
     * @return 采样值的<b>新向量</b>（每次调用新建，不与关键帧共享引用）；
     *         该通道无关键帧时返回 {@code null}
     */
    public static Vector3f sample(List<BedrockAnimationModel.Keyframe> keys, float time) {
        if (keys == null || keys.isEmpty()) return null;
        int last = keys.size() - 1;
        if (time <= keys.get(0).time()) return new Vector3f(keys.get(0).value());
        if (time >= keys.get(last).time()) return new Vector3f(keys.get(last).value());
        // 关键帧已按时间升序，二分查找。
        int lo = 0, hi = last;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (keys.get(mid).time() <= time) lo = mid;
            else hi = mid;
        }
        BedrockAnimationModel.Keyframe a = keys.get(lo);
        BedrockAnimationModel.Keyframe b = keys.get(hi);
        float span = b.time() - a.time();
        // 防御：按升序契约 span 恒为正，此守卫只为避免异常输入下除零
        float f = span <= 0f ? 0f : (time - a.time()) / span;
        return new Vector3f(a.value()).lerp(b.value(), f);
    }

    // =========================================================
    // UV 旋转
    // =========================================================

    /**
     * 把某个面的四个角映射到贴图 UV 矩形上，并应用面内旋转。
     *
     * <p>角序固定：0 = 左上、1 = 左下、2 = 右下、3 = 右上（从面外侧看）。
     * 旋转在给定的 UV 矩形内按 90° 的倍数进行；{@code uvRotation} 非 90° 倍数时
     * 落入 default 分支按 0° 处理（解析器不校验该字段，见 {@link BedrockParser}）。
     * {@code flipU} / {@code flipV} 不在本方法处理，由调用方预先交换矩形边界完成。
     *
     * @param face 面的 UV 定义（本方法读取其 {@code uvRotation}）
     * @param uMin 贴图集内该矩形的归一化横向下界
     * @param uMax 贴图集内该矩形的归一化横向上界
     * @param vMin 贴图集内该矩形的归一化纵向下界
     * @param vMax 贴图集内该矩形的归一化纵向上界
     * @param outU 长度为 4 的输出数组（横向 UV）
     * @param outV 长度为 4 的输出数组（纵向 UV）
     */
    public static void faceUvs(BedrockGeometryModel.FaceUv face, float uMin, float uMax, float vMin, float vMax, float[] outU, float[] outV) {
        outU[0] = uMin; outV[0] = vMin;
        outU[1] = uMin; outV[1] = vMax;
        outU[2] = uMax; outV[2] = vMax;
        outU[3] = uMax; outV[3] = vMin;
        int rotation = ((face.uvRotation() % 360) + 360) % 360;
        if (rotation == 0) return;
        float cx = (uMin + uMax) * 0.5f;
        float cy = (vMin + vMax) * 0.5f;
        float hw = (uMax - uMin) * 0.5f;
        float hh = (vMax - vMin) * 0.5f;
        for (int i = 0; i < 4; i++) {
            float nx = hw == 0f ? 0f : (outU[i] - cx) / hw;
            float ny = hh == 0f ? 0f : (outV[i] - cy) / hh;
            float rx;
            float ry;
            switch (rotation) {
                case 90 -> { rx = -ny; ry = nx; }
                case 180 -> { rx = -nx; ry = -ny; }
                case 270 -> { rx = ny; ry = -nx; }
                default -> { rx = nx; ry = ny; }
            }
            outU[i] = cx + rx * hw;
            outV[i] = cy + ry * hh;
        }
    }
}
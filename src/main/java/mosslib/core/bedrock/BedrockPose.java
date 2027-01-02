package mosslib.core.bedrock;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 骨骼姿态与 cube 变换的实现。
 *
 * <p>渲染器（逐 cube 提交几何，走 {@code PoseStack}）、{@link BoundingBox} 与
 * 碰撞箱计算均从本类取姿态解析与矩阵，保证三者一致。
 *
 * <h2>变换次序</h2>
 * <pre>
 * 骨骼：translate(pivot - parentPivot) → translate(position) → rotate(rotation) → scale(scale)
 * cube：bonePose → translate(cubePivot - bonePivot) → rotate(cubeRotation)
 * 顶点：origin - cubePivot（再经上面的矩阵）
 * </pre>
 * 与 Blockbench 语义及渲染器 {@code PoseStack} 的右乘顺序一致。
 */
public final class BedrockPose {

    private BedrockPose() {}

    // =========================================================
    // 骨骼姿态
    // =========================================================

    /**
     * 骨骼在某一时刻解析后的姿态分量。
     *
     * @param pivot    旋转中心；始终非 null，与骨骼共享同一 {@link Vector3f} 实例，只读使用
     * @param rotation 欧拉角（度）；始终非 null。无动画旋转通道时为骨骼静态值
     *                 （共享骨骼实例，只读使用），有通道时为静态值与采样值之和（新实例）
     * @param position 动画位移；{@code null} 表示无位移
     * @param scale    动画缩放；{@code null} 表示无缩放（等效 1,1,1）
     */
    public record BoneState(Vector3f pivot, Vector3f rotation, Vector3f position, Vector3f scale) {}

    /**
     * 解析骨骼姿态。动画轨道按<b>骨骼名</b>绑定。
     *
     * <p>rotation 通道：采样值与骨骼静态值相加。
     * position / scale 在几何中<b>没有</b>静态值：有采样值时直接采用，否则为 {@code null}，
     * {@link #applyBone} 跳过对应通道。
     *
     * @param bone 骨骼
     * @param anim 当前动画；{@code null} 表示只用静态姿态
     * @param time 动画时间（秒）；采样细节见 {@link BedrockRenderMath#sample}
     * @return 姿态分量；{@code rotation} 始终非 null
     */
    public static BoneState resolve(BedrockGeometryModel.Bone bone, BedrockAnimationModel.Animation anim, float time) {
        Vector3f rotation = bone.rotation();
        Vector3f position = null;
        Vector3f scale = null;
        if (anim != null) {
            BedrockAnimationModel.BoneTracks tracks = anim.bones().get(bone.name());
            if (tracks != null) {
                Vector3f kf = BedrockRenderMath.sample(tracks.rotation(), time);
                if (kf != null) rotation = new Vector3f(bone.rotation()).add(kf);
                kf = BedrockRenderMath.sample(tracks.position(), time);
                if (kf != null) position = kf;
                kf = BedrockRenderMath.sample(tracks.scale(), time);
                if (kf != null) scale = kf;
            }
        }
        return new BoneState(bone.pivot(), rotation, position, scale);
    }

    /**
     * 把骨骼的局部变换写入 {@code dest}，结果 = 父位姿 × 本骨骼局部变换。
     *
     * <p>全零的位移 / 旋转 / 缩放通道被跳过，语义不变。
     *
     * @param dest        目标矩阵，会被覆盖。<b>不得与 parentPose 为同一实例</b>：
     *                    方法先拷贝 parentPose 再就地右乘局部变换，同一实例会改写父位姿，
     *                    污染后续兄弟骨骼的计算
     * @param parentPose  父骨骼的模型空间位姿；根骨骼传单位矩阵（{@code new Matrix4f()}），
     *                    不可为 null
     * @param state       本骨骼姿态
     * @param parentPivot 父骨骼 pivot；根骨骼传 null（此时骨骼 pivot 直接作为平移量）
     */
    public static Matrix4f applyBone(Matrix4f dest, Matrix4f parentPose, BoneState state, Vector3f parentPivot) {
        dest.set(parentPose);
        Vector3f pivot = state.pivot();
        if (parentPivot == null) {
            dest.translate(pivot.x(), pivot.y(), pivot.z());
        } else {
            dest.translate(pivot.x() - parentPivot.x(), pivot.y() - parentPivot.y(), pivot.z() - parentPivot.z());
        }
        Vector3f position = state.position();
        if (position != null && (position.x() != 0f || position.y() != 0f || position.z() != 0f)) {
            dest.translate(position.x(), position.y(), position.z());
        }
        Vector3f rotation = state.rotation();
        if (rotation.x() != 0f || rotation.y() != 0f || rotation.z() != 0f) {
            dest.rotate(BedrockRenderMath.boneRotationEuler(rotation));
        }
        Vector3f scale = state.scale();
        if (scale != null && (scale.x() != 1f || scale.y() != 1f || scale.z() != 1f)) {
            dest.scale(scale.x(), scale.y(), scale.z());
        }
        return dest;
    }

    // =========================================================
    // Cube 变换
    // =========================================================

    /**
     * cube 的旋转中心：自带 pivot 优先，否则跟随骨骼 pivot。
     * 返回值为共享引用（cube 或骨骼的 {@link Vector3f}），只读使用，不要修改。
     */
    public static Vector3f cubePivotOr(BedrockGeometryModel.Cube cube, Vector3f bonePivot) {
        return cube.pivot() != null ? cube.pivot() : bonePivot;
    }

    /**
     * cube 在模型空间的变换矩阵：{@code 骨骼位姿 × 平移到 cube pivot × cube 旋转}。
     *
     * <p>顶点须先减去 {@code cubePivot}（见 {@link #forEachCorner}）。
     * {@code cube.rotation} 为解析期反变换后的内部值，须与
     * {@link BedrockRenderMath#cubeRotationEuler} 的定序配套使用。
     *
     * @param dest       目标矩阵，会被覆盖。<b>不得与 bonePose 为同一实例</b>（理由同 {@link #applyBone}）
     * @param bonePose   所属骨骼的模型空间位姿，不可为 null
     * @param cube       目标 cube
     * @param bonePivot  所属骨骼的 pivot
     */
    public static Matrix4f applyCube(Matrix4f dest, Matrix4f bonePose, BedrockGeometryModel.Cube cube, Vector3f bonePivot) {
        dest.set(bonePose);
        Vector3f cubePivot = cubePivotOr(cube, bonePivot);
        float dx = cubePivot.x() - bonePivot.x();
        float dy = cubePivot.y() - bonePivot.y();
        float dz = cubePivot.z() - bonePivot.z();
        if (dx != 0f || dy != 0f || dz != 0f) {
            dest.translate(dx, dy, dz);
        }
        Vector3f rotation = cube.rotation();
        if (rotation.x() != 0f || rotation.y() != 0f || rotation.z() != 0f) {
            dest.rotate(BedrockRenderMath.cubeRotationEuler(rotation));
        }
        return dest;
    }

    /**
     * 遍历 cube 的 8 个角（坐标已减去 cubePivot，即 cube 局部空间的顶点）。
     *
     * <p>角点顺序：{@code i = 0..7}，bit0 选 x、bit1 选 y、bit2 选 z——
     * 对应位为 0 取 {@code origin} 侧、为 1 取 {@code origin + size} 侧。
     * 负 size 同样成立（此时"size 侧"数值更小），8 个角仍为完整的几何角点。
     *
     * @param cube       目标 cube
     * @param cubePivot  旋转中心（通常来自 {@link #cubePivotOr}）
     * @param consumer   角点回调
     */
    public static void forEachCorner(BedrockGeometryModel.Cube cube, Vector3f cubePivot, CornerConsumer consumer) {
        Vector3f size = cube.size();
        float x0 = cube.origin().x() - cubePivot.x();
        float y0 = cube.origin().y() - cubePivot.y();
        float z0 = cube.origin().z() - cubePivot.z();
        float x1 = x0 + size.x();
        float y1 = y0 + size.y();
        float z1 = z0 + size.z();
        for (int i = 0; i < 8; i++) {
            consumer.accept(
                    (i & 1) == 0 ? x0 : x1,
                    (i & 2) == 0 ? y0 : y1,
                    (i & 4) == 0 ? z0 : z1);
        }
    }

    /** 角点回调。 */
    @FunctionalInterface
    public interface CornerConsumer {
        void accept(float x, float y, float z);
    }

    /**
     * cube 是否完全退化（三轴尺寸都为 0）。这类 cube 不产生可见几何，包围盒跳过它。
     *
     * <p>与 {@link BedrockGeometryModel.Cube#hasVolume()} 的区别：单轴为 0 的平面片
     * {@code hasVolume()} 为 false，但本方法也为 false——它仍有可见面，<b>会</b>参与包围盒。
     * 两个谓词不是互补关系。
     */
    public static boolean isDegenerate(BedrockGeometryModel.Cube cube) {
        Vector3f s = cube.size();
        return s.x() == 0f && s.y() == 0f && s.z() == 0f;
    }

    // =========================================================
    // 包围盒累加
    // =========================================================

    /**
     * 可变 AABB 累加器，各使用方（包围盒、碰撞箱计算等）共用。
     *
     * <p>只依赖 JOML，不引入 {@code net.minecraft.world.phys.AABB}；
     * 调用方需要游戏 AABB 时自行转换。
     */
    public static final class AabbAccumulator {
        private float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        private float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

        /** 并入一个点。 */
        public void include(float x, float y, float z) {
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (z < minZ) minZ = z;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
            if (z > maxZ) maxZ = z;
        }

        /**
         * 把一个 cube 的 8 个角变换到模型空间后并入；完全退化的 cube 跳过。
         *
         * @param bonePose  所属骨骼的模型空间位姿
         * @param cube      目标 cube
         * @param bonePivot 所属骨骼的 pivot
         * @param scratch   暂存矩阵，会被覆盖。<b>不得与 bonePose 为同一实例</b>
         *                  （内部经 {@link #applyCube}，同一实例会污染 bonePose）
         * @param temp      暂存向量，会被覆盖；可在多次调用间复用
         */
        public void includeCube(Matrix4f bonePose, BedrockGeometryModel.Cube cube, Vector3f bonePivot, Matrix4f scratch, Vector3f temp) {
            if (isDegenerate(cube)) return;
            Vector3f cubePivot = cubePivotOr(cube, bonePivot);
            applyCube(scratch, bonePose, cube, bonePivot);
            forEachCorner(cube, cubePivot, (x, y, z) -> {
                temp.set(x, y, z);
                scratch.transformPosition(temp);
                include(temp.x, temp.y, temp.z);
            });
        }

        /** 尚未并入任何点时为 true。 */
        public boolean isEmpty() { return maxX < minX; }
        public float minX() { return minX; }
        public float minY() { return minY; }
        public float minZ() { return minZ; }
        public float maxX() { return maxX; }
        public float maxY() { return maxY; }
        public float maxZ() { return maxZ; }
    }
}
package mosslib.core.bedrock;

import org.joml.Vector3f;

/**
 * Bedrock / Blockbench 坐标 → Minecraft 坐标的<b>唯一</b>转换定式。
 *
 * <p>所有轴向语义只在这里定义一次；修改任何轴向语义只改本类，不在调用点打补丁。
 *
 * <h2>两个坐标系</h2>
 * <ul>
 * <li><b>Bedrock</b>：左手系。+X 右、+Y 上、+Z 前（模型面对 +Z）。</li>
 * <li><b>Minecraft</b>：右手系。+X 东、+Y 上、+Z 南。</li>
 * </ul>
 *
 * <h2>约定</h2>
 * <ul>
 * <li>位置类（cube origin / pivot / 动画 position）：X 镜像 {@code (-x, y, z)}。</li>
 * <li>旋转类（骨骼静态 / cube / 动画 rotation）：导出反变换 {@code (-x, -y, z)}。
 *     骨骼静态旋转与动画旋转相加后用同一个矩阵旋转，三处必须同约定。</li>
 * <li>缩放：不转换（各轴独立倍率，镜像不改变量值）。</li>
 * </ul>
 *
 * @param mirrorGeometry  几何是否转换（见 {@link #applyBone} / {@link #applyCube}）
 * @param mirrorAnimation 动画转换是否启用：位移做 X 镜像 {@code (-px, py, pz)}，
 *                        旋转做导出反变换 {@code (-rx, -ry, rz)}，与几何侧同约定。
 *                        两个 flag 须同值：几何转换而动画不转换会使 pivot 与
 *                        position 不在同一坐标系
 */
public record BedrockAxes(boolean mirrorGeometry, boolean mirrorAnimation) {

    /**
     * 生产定式：几何转换、动画转换启用。cube 的固定 {@code XYZ} 定序与
     * {@link #applyCube} 的 {@code (-x, -y, z)} 反变换配套使用，
     * 详见 {@link BedrockRenderMath} 类文档。
     */
    public static final BedrockAxes DEFAULT = new BedrockAxes(true, true);

    /** 完全不转换。用于单元测试里对照原始 JSON 数据。 */
    public static final BedrockAxes IDENTITY = new BedrockAxes(false, false);

    /** 动画转换是否启用（供动画采样侧查询）。 */
    public boolean mirrorsAnimation() {
        return mirrorAnimation;
    }

    // =========================================================
    // 骨骼
    // =========================================================

    /**
     * 就地转换骨骼的 pivot 与 rotation：pivot 做 X 镜像，rotation 取导出反变换
     * {@code (-x, -y, z)}——与 cube（{@link #applyCube}）和动画旋转通道
     * （{@link #applyAnimationRotation}）是<b>同一条约定</b>：基岩把骨骼静态旋转
     * 与动画旋转相加后用同一个矩阵旋转。
     */
    public void applyBone(Vector3f pivot, Vector3f rotation) {
        if (!mirrorGeometry) return;
        pivot.set(-pivot.x(), pivot.y(), pivot.z());
        rotation.set(-rotation.x(), -rotation.y(), rotation.z());
    }

    // =========================================================
    // 立方体
    // =========================================================

    /**
     * 就地转换 cube 的几何：origin 做 X 镜像，pivot 同步，rotation 施加导出反变换。
     *
     * <p><b>调用顺序</b>：必须已经完成 inflate——若在膨胀前镜像，膨胀量会把模型整体推偏。
     * 镜像通过 {@code -(origin.x + size.x)} 把 {@code [x0, x1]} 映射为 {@code [-x1, -x0]}。
     *
     * <p><b>rotation</b>：施加 {@code (-x, -y, z)}。这是 Blockbench 导出 JSON 时对
     * cube {@code rotation} 所做变换的逆（该变换自逆，重做一次即恢复 Blockbench 内部值）；
     * 之后须按 {@link BedrockRenderMath#cubeRotationEuler} 的固定 {@code XYZ} 定序组合，
     * 两者配套使用。
     *
     * @param mirror <b>本方法未使用</b>：Blockbench 的 mirror 只翻转 U
     *               （见 {@link BedrockGeometryModel.Cube}），不影响顶点位置；
     *               参数保留仅为与解析调用点签名对齐
     */
    public void applyCube(Vector3f origin, Vector3f size, Vector3f pivot, Vector3f rotation, boolean mirror) {
        if (mirrorGeometry) {
            // [x0, x1] → [-x1, -x0]
            origin.set(-(origin.x() + size.x()), origin.y(), origin.z());
            if (pivot != null) {
                pivot.set(-pivot.x(), pivot.y(), pivot.z());
            }
            // 导出变换的逆（自逆），见方法 Javadoc
            rotation.set(-rotation.x(), -rotation.y(), rotation.z());
        }
    }

    // =========================================================
    // 动画
    // =========================================================

    /**
     * 转换动画旋转关键帧的分量：导出反变换 {@code (-rx, -ry, rz)}，
     * 与 {@link #applyBone} / {@link #applyCube} 同约定。
     */
    public Vector3f applyAnimationRotation(float rx, float ry, float rz) {
        if (!mirrorAnimation) return new Vector3f(rx, ry, rz);
        return new Vector3f(-rx, -ry, rz);
    }

    /** 转换动画位移关键帧的分量：X 镜像 {@code (-px, py, pz)}，与 pivot 的镜像同约定。 */
    public Vector3f applyAnimationPosition(float px, float py, float pz) {
        if (!mirrorAnimation) return new Vector3f(px, py, pz);
        return new Vector3f(-px, py, pz);
    }
}
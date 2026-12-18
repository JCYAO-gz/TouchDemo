package cn.readpad.touchdemo.board;

/** 一条活动中的手指轨迹（仅保存增量绘制所需的最后位置）。 */
class Stroke {
    /** 来源 + 触点 id 的复合键。 */
    final long key;
    final int sourceId;
    final int rawId;
    int color;
    float lastX;
    float lastY;
    long lastSeen;
    /** 平滑后的速度（px/ms），用于轨迹预测外推。 */
    float vx;
    float vy;

    /**
     * 用最新真实点更新平滑速度：对相邻两点的瞬时速度做指数平滑（α=0.5），
     * 过滤雷达报文的坐标抖动，同时跟得上转向；停顿（位移为 0）时速度自然衰减。
     * 拐弯时方向突变，若直接按 0.5 混合，旧方向分量还会残留两三个报文周期（黄色射线甩向弯外）；
     * 因此方向改变较明显时优先采用新方向，只保留少量旧方向做平滑。
     */
    void updateMotion(float x, float y, long now) {
        long dt = now - lastSeen;
        if (dt <= 0) {
            return;
        }
        // 限制单步时间上限，避免长时间停顿后恢复时的瞬时速度异常放大
        float stepDt = Math.min(dt, 100);
        float ivx = (x - lastX) / stepDt;
        float ivy = (y - lastY) / stepDt;
        float prevSpeed = (float) Math.hypot(vx, vy);
        float newSpeed = (float) Math.hypot(ivx, ivy);
        float alpha = 0.5f;
        if (prevSpeed > 0.01f && newSpeed > 0.01f) {
            float cos = (vx * ivx + vy * ivy) / (prevSpeed * newSpeed);
            if (cos < 0.7f) {
                // 方向夹角大于约 45°：认为在拐弯，快速切到新方向，避免黄色预测甩出弯外
                alpha = 0.85f;
            }
        }
        vx = vx * (1f - alpha) + ivx * alpha;
        vy = vy * (1f - alpha) + ivy * alpha;
    }

    Stroke(long key, int sourceId, int rawId, int color) {
        this.key = key;
        this.sourceId = sourceId;
        this.rawId = rawId;
        this.color = color;
    }
}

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
        vx = vx * 0.5f + ivx * 0.5f;
        vy = vy * 0.5f + ivy * 0.5f;
    }

    Stroke(long key, int sourceId, int rawId, int color) {
        this.key = key;
        this.sourceId = sourceId;
        this.rawId = rawId;
        this.color = color;
    }
}

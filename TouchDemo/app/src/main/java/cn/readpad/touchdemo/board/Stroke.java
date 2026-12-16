package cn.readpad.touchdemo.board;

/** 一条活动中的手指轨迹（仅保存增量绘制所需的最后位置）。 */
class Stroke {
    /** 来源 + 触点 id 的复合键。 */
    final long key;
    final int sourceId;
    final int rawId;
    final int color;
    float lastX;
    float lastY;
    long lastSeen;

    Stroke(long key, int sourceId, int rawId, int color) {
        this.key = key;
        this.sourceId = sourceId;
        this.rawId = rawId;
        this.color = color;
    }
}

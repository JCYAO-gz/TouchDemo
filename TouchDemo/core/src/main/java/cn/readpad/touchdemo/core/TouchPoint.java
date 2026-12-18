package cn.readpad.touchdemo.core;

/** 一个 HID 触点：id 为 6 bit 轨迹号，state 1=按下 0=抬起，坐标为 0~16384 逻辑域。 */
public class TouchPoint {
    /** 来源设备编号：不同 HID 设备的同名触点 id 不会互相串线。 */
    public final int sourceId;
    public final int id;
    public final int state;
    public final int rawX;
    public final int rawY;

    public TouchPoint(int sourceId, int id, int state, int rawX, int rawY) {
        this.sourceId = sourceId;
        this.id = id;
        this.state = state;
        this.rawX = rawX;
        this.rawY = rawY;
    }

    /** 兼容旧调用：来源视为 0。 */
    public TouchPoint(int id, int state, int rawX, int rawY) {
        this(0, id, state, rawX, rawY);
    }

    /** 绘制层使用的复合轨迹键（来源 + 触点 id）。 */
    public long strokeKey() {
        return ((long) sourceId << 32) | (id & 0xFFFFFFFFL);
    }

    @Override
    public String toString() {
        return "TouchPoint{src=" + sourceId + ", id=" + id + ", state=" + state
                + ", x=" + rawX + ", y=" + rawY + '}';
    }
}

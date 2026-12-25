package cn.readpad.touchdemo.board;

/**
 * 画布样式：决定绘制时的底色与背景装饰。
 * 以后新增画布只需在枚举里增加一项；需要额外背景装饰时在
 * {@link DrawView#postToSurface()} 中按样式绘制，互不影响其他画布。
 */
enum CanvasStyle {
    BLACKBOARD("blackboard", "黑板"),
    WHITEBOARD("whiteboard", "白板"),
    GRID("grid", "网格"),
    GRID_29("grid29", "网格29×29");

    /** 持久化用的键。 */
    final String key;
    /** 下拉列表显示名。 */
    final String label;

    CanvasStyle(String key, String label) {
        this.key = key;
        this.label = label;
    }

    /** 画布底色：白板为白，其余为黑。 */
    int backgroundColor() {
        return this == WHITEBOARD ? 0xFFFFFFFF : 0xFF000000;
    }

    /** 网格是画布的一种，背景装饰由 DrawView 按样式绘制。 */
    boolean hasGrid() {
        return this == GRID || this == GRID_29;
    }

    /** 网格行列数：9×9 网格为 9 格，网格29×29 为 29 条线（从左/上边线到右/下边线）。 */
    int gridCells() {
        return this == GRID_29 ? 29 : 9;
    }

    /** 是否在格子中心标注序号（仅 9×9 网格）；29×29 网格改为在左边/下边标注行号、列号。 */
    boolean gridCellNumbers() {
        return this == GRID;
    }

    static CanvasStyle fromKey(String key) {
        for (CanvasStyle s : values()) {
            if (s.key.equals(key)) {
                return s;
            }
        }
        return GRID;
    }
}

package org.gms.server.maps;

/**
 * 地图里的一根绳子或梯子，来自 WZ 的 {@code ladderRope} 节点。
 *
 * <p>{@code isLadder} 为 {@code true} 表示 WZ 的 {@code l} 字段为 1（梯子），否则是绳子。
 *
 * <p>为什么需要它：GCMoveSystem 的地形模型要靠这份数据判断「能不能爬上去」，
 * 而原生服务端只把 ladderRope 当成客户端自己的事，服务端从不解析 —— 于是机器人
 * 遇到需要爬绳的图只能干等。这里补上服务端侧的只读副本。
 *
 * @author WorkBuddy
 * @since 2026-11-04
 */
public record Rope(int x, int y1, int y2, boolean isLadder) {

    /** 绳子顶端（y 越小越高）。 */
    public int topY() {
        return Math.min(y1, y2);
    }

    /** 绳子底端（y 越大越低）。 */
    public int bottomY() {
        return Math.max(y1, y2);
    }
}

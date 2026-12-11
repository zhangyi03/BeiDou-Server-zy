package org.gms.soloMapling.server;

/**
 * 版本门控：判断某个传送门/地图在当前服务端版本里是否可用。
 *
 * <p>上游的实现会从 {@code portal_versions.yaml} 读一份「哪些 portal 在旧版本不存在」的
 * 黑名单。本项目没有那份黑名单，也不打算引入 yaml 依赖 —— 因此这里保持「全部可用」，
 * 语义等价于黑名单为空。真需要门控时，往 {@link #OMITTED_PORTALS} 里加 id 即可。
 *
 * <p>保留这个类是因为 {@code GCTaxi} / {@code GCWorldGraph} 有静态导入，删掉会连带改动。
 *
 * @author WorkBuddy
 * @since 2026-11-04
 */
public final class MapleVersionManager {

    /** 当前模拟的服务端版本号。 */
    public static final int VERSION = 55;

    /** 在旧版本中不存在的 portal id 黑名单（目前为空）。 */
    private static final java.util.Set<Integer> OMITTED_PORTALS = java.util.Set.of();

    private MapleVersionManager() {
    }

    public static int getVersion() {
        return VERSION;
    }

    /**
     * 这个 portal 在当前版本里是否可用。
     *
     * @param portalId 传送门 id（上游传的是地图 id，语义上等同）
     * @return 不在黑名单里即为 {@code true}
     */
    public static boolean isPortalinCurrentVersion(int portalId) {
        return !OMITTED_PORTALS.contains(portalId);
    }
}

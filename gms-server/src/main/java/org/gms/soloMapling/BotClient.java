package org.gms.soloMapling;

import java.util.concurrent.atomic.AtomicInteger;
import org.gms.client.Character;
import org.gms.client.Client;
import org.gms.net.packet.Packet;

/**
 * 机器人专用的无头客户端。
 *
 * <p>两种用法：
 * <ul>
 *   <li>{@link BotGeneration#getBotClient()} 的<b>共享路由客户端</b>：只用来查
 *       {@code getChannelServer()}/{@code getMapFactory()}，永远不挂 player；</li>
 *   <li>{@link #forBot(int, int)} 的<b>每机器人私有客户端</b>：上线时 {@link #attach(Character)}
 *       把角色挂成 {@code getPlayer()}，让通用服务端代码（反应堆掉落、背包搬运、地图脚本、
 *       NPC 对话表…）拿到正确的「当前角色」。上游 open-source 的 HeadlessClient 就是这个模型。</li>
 * </ul>
 *
 * <p>两者都没有 socket，也不需要 socket；{@code world}/{@code channel} 决定频道路由。
 *
 * <p>四个覆写都是「防止基类踩空」：
 * <ul>
 *   <li>{@link #sendPacket} —— 基类直接 {@code ioChannel.writeAndFlush}，机器人没有
 *       ioChannel，不覆盖必 NPE（所有 announce* 帮助方法最终都会走到这里）；</li>
 *   <li>{@link #isLoggedIn} —— 一堆玩家代码路径以它为门禁，机器人必须恒为 true；</li>
 *   <li>{@link #updateLoginState} —— 基类会 UPDATE accounts 并把会话注册进
 *       SessionCoordinator，机器人不该产生这两类副作用；</li>
 *   <li>{@link #disconnectSession}/{@link #closeSession} —— 基类会 close 真正的 ioChannel。</li>
 * </ul>
 *
 * <p>⚠️ {@code remoteAddress} 必须与任何真实账号、其他机器人都不能重名
 * （SessionCoordinator 拿它当 hwid 缓存的键），私有客户端按 {@code bot-headless#序号} 生成。
 *
 * @author WorkBuddy
 * @since 2026-10-17
 */
public class BotClient extends Client {

    /**
     * 无头客户端的固定远端标识前缀，切勿用于真实连接。
     */
    public static final String REMOTE_ADDRESS = "bot-headless";

    /**
     * 会话序号：每个机器人一个客户端，{@code remoteAddress} 必须互不相同
     * （SessionCoordinator 拿它当 hwid 缓存的键）。
     */
    private static final AtomicInteger SESSION_SEQ = new AtomicInteger();

    /**
     * 共用的「路由」客户端：只用来查频道 / 地图工厂，永远不挂 player。
     */
    public BotClient(int world, int channel) {
        // (Type, sessionId, remoteAddress, PacketProcessor, world, channel)
        this(world, channel, REMOTE_ADDRESS);
    }

    private BotClient(int world, int channel, String remoteAddress) {
        super(null, -1L, remoteAddress, null, world, channel);
    }

    /**
     * 给一个机器人开私有客户端。
     *
     * <p>每个机器人必须独享一个 Client，并在上线时 {@link #attach(Character)} 把 player 挂上——
     * 服务端大量通用代码（反应堆掉落、{@code InventoryManipulator}、地图脚本、NPC 对话管理…）
     * 都以 {@code client.getPlayer()} 为上下文。共用一个客户端且 player 恒为 null 时，
     * 这些路径要么直接 return、要么 NPE，OPQ 的云片掉落/拾取/交接全卡死在这上面。
     */
    public static BotClient forBot(int world, int channel) {
        return new BotClient(world, channel, REMOTE_ADDRESS + "#" + SESSION_SEQ.incrementAndGet());
    }

    /**
     * 机器人上线后把角色挂到自己的客户端上，使 {@code getPlayer()} 恒等于自己。
     *
     * <p>顺带把 {@code accID} 对齐成角色所属账号：真人的 {@code client.getAccID()} 一直等于
     * 当前角色的 accountId，机器人也照此维护，免得有代码拿两者比较时对不上。
     */
    public void attach(Character bot) {
        setPlayer(bot);
        setAccID(bot == null ? 0 : bot.getAccountId());
    }

    /**
     * 机器人下线时摘掉角色，避免残留引用。
     */
    public void detach() {
        setPlayer(null);
        setAccID(0);
    }

    @Override
    public void sendPacket(Packet packet) {
        // 机器人没有 socket，发给它的封包直接丢弃
    }

    @Override
    public boolean isLoggedIn() {
        return true;
    }

    @Override
    public boolean updateLoginState(int newState) {
        // 无头客户端：不写 accounts.loggedin，也不注册在线会话。
        // 返回值语义是「这次状态切换是否成功」，调用方（如 PlayerLoggedinHandler）
        // 拿到 false 会直接踢人，机器人必须假装成功，否则一旦有人走到这条路径就被断开。
        return true;
    }

    @Override
    public void disconnectSession() {
        // 没有 socket 可断
    }

    @Override
    public void closeSession() {
        // 没有会话可关
    }

    /**
     * 机器人不参与真人的账号级存档会话（{@code CharacterSaveService}）：
     * 机器人的物品/外观由 {@code BotInventorySaver} 等独立入口落库，不走角色最终存档。
     * <p>若照常 {@code openSession}，机器人下线时不会有人关闭该会话，
     * 档案「编辑后重启」（despawn + spawn）或再次上线会因旧会话未关闭被拒绝：
     * “旧会话存档尚未完成或存档会话已失效，请稍后重试”。
     */
    @Override
    public void acquireCharacterSaveSession(int accountId, int characterId) {
        // 无头客户端：不建立存档会话
    }
}

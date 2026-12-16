package org.gms.soloMapling.ArtificialPlayer.BotTypes.KerningPQ;

import org.gms.client.Character;
import org.gms.soloMapling.ArtificialPlayer.BotCommandsPack.SocialCommands;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Shared values for the Kerning Party Quest bots: the quest's level range, map and item ids,
 * geometry of stages 2-4, timing constants and dialogue lines.
 *
 * <p>Ported from SoloMapling's {@code KPQConstants}/{@code KPQBotDialogue.yaml}; dialogue is
 * embedded here because this project has no YAML dialogue loader.
 */
public final class KpqPlan {

    private KpqPlan() {
    }

    /** Level range the quest accepts; bots outside it refuse invites. */
    public static final int MIN_LEVEL = 21;
    public static final int MAX_LEVEL = 30;

    /** Event instances of this quest are named with this prefix (see KerningPQ.js). */
    public static final String EVENT_NAME_PREFIX = "Kerning";

    /** Prefix of the per-stage event properties shared with the stage NPC script (9020001.js). */
    public static final String STAGE_PROPERTY_PREFIX = "kpqbot_stg";

    public static final int TOWN_MAP = 103000000;
    public static final int ENTRY_MAP = 103000800;
    public static final int FINAL_STAGE = 103000804;
    public static final int BONUS_MAP = 103000805;
    public static final int EXIT_MAP = 103000890;
    public static final int ITEM_PASS = 4001008;
    public static final int ITEM_COUPON = 4001007;

    /** Vertical padding of a boss's attack reach on the final stage. */
    public static final int FINAL_STAGE_BOSS_Y_PAD = 100;
    public static final int[] STAGE_ONE_ANSWERS = {10, 35, 20, 25, 25, 30, 8};
    public static final int[] STAGE_ONE_WEIGHTS = {4, 1, 3, 2, 2, 1, 5};
    public static final Point STAGE_ONE_NPC = new Point(592, 106);
    public static final Point STAGE_ONE_EXIT = new Point(716, 106);
    public static final Point STAGE_FIVE_EXIT = new Point(305, -2717); // Cloto, who opens the bonus stage
    public static final long STAGE_FIVE_EMPTY_SETTLE_MS = 1_500;

    public static final long STAGE_ONE_TICK_MS = 400;
    public static final long COMBAT_TICK_MS = 300;
    public static final long COUPON_STALL_MS = 5_000;
    public static final long COUPON_RETRY_MS = 3_000;
    public static final long RECRUIT_INTERVAL_MS = 18_000;
    public static final long HOME_RETRY_MS = 12_000;
    public static final long APPROACH_TIMEOUT_MS = 12_000;
    public static final long RETRY_TARGET_MS = 3_000;
    public static final int APPROACH_PROGRESS_PX = 20;
    public static final int TARGET_MOVE_PX = 40;
    public static final long PUZZLE_RETRY_MS = 10_000;
    public static final long PUZZLE_RETEST_MS = 10_000;

    // ---- Dialogue lines (KPQBotDialogue.yaml) ---------------------------------

    public static final String[] RECRUIT_LINES = {
            "%s 求组废弃组队",
            "%s 开组废弃组队，来人了",
            "有没有废弃组队缺 %s ？",
            "%s 找个废弃组队",
            "有人打废弃组队吗？%s 在这"
    };
    public static final String[] ASSIGNMENT_LINES = {
            "%d 张",
            "%d 张券",
            "我要 %d 张",
            "%d 张，轻松"
    };
    public static final String[] PASS_DROP_LINES = {
            "通行证丢出口了，%s 来拿",
            "%s，通行证在这",
            "通行证丢在出口了，%s"
    };
    public static final String[] PUZZLE_HINT_LINES = {
            "%s 换个%s试试",
            "%s，要不要换个%s？",
            "%s，试试别的%s？"
    };
    public static final String[] STAGE_CLEAR_LINES = {
            "耶！",
            "哈哈",
            "走起！",
            "终于过了……",
            "漂亮！",
            "轻松！",
            "搞定！"
    };

    // ---- Puzzle geometry (stages 2-4) ---------------------------------------
    // STAGE_AREAS.get(i) holds the check areas of stage i + 2 (stage 2: four ropes, stage 3: five
    // platforms, stage 4: six barrels). STAGE_COMBINATIONS.get(i) lists every accepted answer for
    // that stage as a 0/1 mask over the same areas; every accepted answer occupies exactly three of them.

    static final List<List<Rectangle>> STAGE_AREAS = List.of(
            List.of(
                    new Rectangle(-755, -132, 4, 218), new Rectangle(-721, -340, 4, 166),
                    new Rectangle(-586, -326, 4, 150), new Rectangle(-483, -181, 4, 222)),
            List.of(
                    new Rectangle(608, -180, 140, 50), new Rectangle(791, -117, 140, 45),
                    new Rectangle(958, -180, 140, 50), new Rectangle(876, -238, 140, 45),
                    new Rectangle(702, -238, 140, 45)),
            List.of(
                    new Rectangle(910, -236, 35, 5), new Rectangle(877, -184, 35, 5),
                    new Rectangle(946, -184, 35, 5), new Rectangle(845, -132, 35, 5),
                    new Rectangle(910, -132, 35, 5), new Rectangle(981, -132, 35, 5))
    );
    static final List<List<int[]>> STAGE_COMBINATIONS = List.of(
            List.of(new int[]{0, 1, 1, 1}, new int[]{1, 0, 1, 1},
                    new int[]{1, 1, 0, 1}, new int[]{1, 1, 1, 0}),
            List.of(platforms(1, 2, 3), platforms(1, 2, 4),
                    platforms(1, 2, 5), platforms(1, 3, 4),
                    platforms(1, 3, 5), platforms(1, 4, 5),
                    platforms(2, 3, 4), platforms(2, 3, 5),
                    platforms(2, 4, 5), platforms(3, 4, 5)),
            List.of(barrels(1, 2, 3), barrels(1, 2, 4), barrels(1, 2, 5),
                    barrels(1, 2, 6), barrels(1, 3, 4), barrels(1, 3, 5),
                    barrels(1, 3, 6), barrels(1, 4, 5), barrels(1, 4, 6),
                    barrels(1, 5, 6), barrels(2, 3, 4), barrels(2, 3, 5),
                    barrels(2, 3, 6), barrels(2, 4, 5), barrels(2, 4, 6),
                    barrels(2, 5, 6), barrels(3, 4, 5), barrels(3, 4, 6),
                    barrels(3, 5, 6), barrels(4, 5, 6))
    );

    private static int[] platforms(int first, int second, int third) {
        return occupiedPositions(5, first, second, third);
    }

    private static int[] barrels(int first, int second, int third) {
        return occupiedPositions(6, first, second, third);
    }

    private static int[] occupiedPositions(int count, int first, int second, int third) {
        int[] combination = new int[count];
        combination[first - 1] = 1;
        combination[second - 1] = 1;
        combination[third - 1] = 1;
        return combination;
    }

    // ---- Dialogue helpers -----------------------------------------------------

    public static String pickLine(String[] lines) {
        if (lines == null || lines.length == 0) {
            return null;
        }
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    public static void say(Character bot, String[] lines, Object... args) {
        if (bot == null || lines == null || lines.length == 0) {
            return;
        }
        String line = pickLine(lines);
        if (line == null) {
            return;
        }
        String message = args == null || args.length == 0 ? line : String.format(line, args);
        SocialCommands.BotSpeak(bot, message);
    }
}

package red.jackf.lenientdeath;

import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Adds a glowing outline to dropped items for players to easily find their items again.
 * CONNECTOR variant: uses vanilla server-side glow visible to all players (no per-player control).
 */
public class ItemGlow {
    private static final int ITEM_MAX_AGE = 6000;
    private static final int ITEM_FLASH_INTERVAL_TICKS = 10;
    private static final String TEAM_PREFIX = "ld_glow_";

    /**
     * Tracks glowing items and their current color. WeakHashMap so unloaded entities get cleaned up.
     */
    private static final Map<ItemEntity, ChatFormatting> trackedItems = Collections.synchronizedMap(new WeakHashMap<>());

    private ItemGlow() {}

    /**
     * Add the outline to a given entity. Visible to all players in the CONNECTOR variant.
     *
     * @param player Player whose items were dropped.
     * @param entity Item that was dropped.
     */
    public static void addItemGlow(ServerPlayer player, ItemEntity entity) {
        var config = LenientDeath.CONFIG.instance().droppedItemGlow;
        if (!config.enabled) return;

        entity.setGlowingTag(true);

        Scoreboard scoreboard = player.server.overworld().getScoreboard();
        ChatFormatting initialColor = ChatFormatting.GREEN;
        PlayerTeam team = getOrCreateTeam(scoreboard, initialColor);
        scoreboard.addPlayerToTeam(entity.getStringUUID(), team);

        trackedItems.put(entity, initialColor);
    }

    /**
     * Tick all tracked glowing items — update colors and clean up removed items.
     */
    public static void tick(ServerLevel level) {
        if (trackedItems.isEmpty()) return;

        Scoreboard scoreboard = level.getScoreboard();
        Iterator<Map.Entry<ItemEntity, ChatFormatting>> it = trackedItems.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<ItemEntity, ChatFormatting> entry = it.next();
            ItemEntity item = entry.getKey();

            // Clean up removed/picked-up items
            if (item.isRemoved()) {
                scoreboard.removePlayerFromTeam(item.getStringUUID());
                item.setGlowingTag(false);
                it.remove();
                continue;
            }

            // Determine new color
            ChatFormatting newColor;
            if (item.getAge() == -32768) { // infinite lifetime
                newColor = ChatFormatting.LIGHT_PURPLE;
            } else {
                int timeRemaining = ITEM_MAX_AGE - item.getAge();
                newColor = getColourForTimeLeft(timeRemaining);
            }

            ChatFormatting currentColor = entry.getValue();

            // Handle flash-off phase (null = glow off)
            if (newColor == null) {
                item.setGlowingTag(false);
                if (currentColor != null) {
                    scoreboard.removePlayerFromTeam(item.getStringUUID());
                    entry.setValue(null);
                }
            } else {
                item.setGlowingTag(true);
                if (currentColor != newColor) {
                    PlayerTeam team = getOrCreateTeam(scoreboard, newColor);
                    scoreboard.addPlayerToTeam(item.getStringUUID(), team);
                    entry.setValue(newColor);
                }
            }
        }
    }

    /**
     * Clean up all glow teams on server stop.
     */
    public static void cleanup(MinecraftServer server) {
        Scoreboard scoreboard = server.overworld().getScoreboard();

        // Remove all ld_glow_ teams
        for (ChatFormatting color : ChatFormatting.values()) {
            String teamName = TEAM_PREFIX + color.getName();
            PlayerTeam team = scoreboard.getPlayerTeam(teamName);
            if (team != null) {
                scoreboard.removePlayerTeam(team);
            }
        }

        trackedItems.clear();
    }

    private static PlayerTeam getOrCreateTeam(Scoreboard scoreboard, ChatFormatting color) {
        String teamName = TEAM_PREFIX + color.getName();
        PlayerTeam team = scoreboard.getPlayerTeam(teamName);
        if (team == null) {
            team = scoreboard.addPlayerTeam(teamName);
            team.setColor(color);
        }
        return team;
    }

    /**
     * Get the appropriate outline colour for a given item's lifetime.
     *
     * <ul>
     * <li> \inf - 5m  : Aqua </li>
     * <li> 5m   - 3m  : Green </li>
     * <li> 3m   - 2m  : Yellow </li>
     * <li> 2m   - 1m  : Orange </li>
     * <li> 1m   - 30s : Red </li>
     * <li> 30s  - 0s  : Flashing Red, 1 second interval </li>
     * </ul>
     *
     * @param timeLeftTicks How many ticks an item has left to live.
     * @return Colour for the outline to take.
     */
    @Nullable
    private static ChatFormatting getColourForTimeLeft(int timeLeftTicks) {
        int timeLeftSeconds = timeLeftTicks / SharedConstants.TICKS_PER_SECOND;
        if (timeLeftSeconds > 300) return ChatFormatting.AQUA;
        if (timeLeftSeconds > 180) return ChatFormatting.GREEN;
        if (timeLeftSeconds > 120) return ChatFormatting.YELLOW;
        if (timeLeftSeconds > 60) return ChatFormatting.GOLD;
        if (timeLeftSeconds > 30) return ChatFormatting.RED;
        return (timeLeftTicks % ITEM_FLASH_INTERVAL_TICKS) < (ITEM_FLASH_INTERVAL_TICKS / 2) ? ChatFormatting.RED : null;
    }
}

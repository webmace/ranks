package de.vigo.ranks.listener;

import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.service.RankService;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;

import java.util.Optional;

/**
 * Listener für Join/Quit, Chat-Formatierung, Rang-Schutz und automatischen OP-Sync.
 */
public final class PlayerRankListener implements Listener {

    private final RankService rankService;

    public PlayerRankListener(RankService rankService) {
        this.rankService = rankService;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        rankService.applyToPlayer(player);

        if (rankService.getConfig().display().joinQuit() && event.joinMessage() != null) {
            event.joinMessage(rankService.formatJoin(player));
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();

        if (rankService.getConfig().display().joinQuit() && event.quitMessage() != null) {
            event.quitMessage(rankService.formatQuit(player));
        }

        rankService.cleanupPlayer(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        if (!rankService.getConfig().display().chat()) {
            return;
        }
        event.renderer((source, sourceDisplayName, message, viewer) ->
                rankService.formatChat(source, message)
        );
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (raw.isEmpty()) {
            return;
        }

        String[] parts = raw.split("\\s+");
        String commandName = RanksConfig.normalizeCommandName(parts[0]);

        if (commandName.equals("op") || commandName.equals("deop")) {
            rankService.scheduleOpCheck();
        }

        RanksConfig.ProtectionSettings protection = rankService.getConfig().protection();
        if (!protection.enabled() || !protection.protectedCommands().contains(commandName) || parts.length < 2) {
            return;
        }

        Player actor = event.getPlayer();
        String targetToken = parts[1];

        if (targetToken.startsWith("@")) {
            if (!rankService.canActOnAllOnline(actor)) {
                event.setCancelled(true);
                actor.sendMessage(rankService.parseMiniMessage(protection.deniedMessage()));
            }
            return;
        }

        Optional<RankService.ResolvedTarget> targetOpt = rankService.resolveTarget(targetToken);
        if (targetOpt.isPresent() && !rankService.canActOn(actor, targetOpt.get())) {
            event.setCancelled(true);
            actor.sendMessage(rankService.parseMiniMessage(protection.deniedMessage()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent event) {
        String raw = event.getCommand().trim();
        if (raw.isEmpty()) {
            return;
        }
        String firstToken = raw.split("\\s+", 2)[0];
        String commandName = RanksConfig.normalizeCommandName(firstToken);
        if (commandName.equals("op") || commandName.equals("deop")) {
            rankService.scheduleOpCheck();
        }
    }
}

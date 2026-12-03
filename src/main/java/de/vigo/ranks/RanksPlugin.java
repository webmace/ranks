package de.vigo.ranks;

import de.vigo.ranks.command.RankCommand;
import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.listener.PlayerRankListener;
import de.vigo.ranks.service.RankService;
import de.vigo.ranks.storage.PlayerRankStore;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.List;

/**
 * Hauptklasse des Ranks-Plugins für Paper 26.2.
 */
public final class RanksPlugin extends JavaPlugin {

    private static final long OP_SYNC_INTERVAL_TICKS = 40L; // alle 2 Sekunden

    private RankService rankService;
    private BukkitTask opSyncTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        registerPermissions();

        RanksConfig ranksConfig = RanksConfig.load(getConfig(), getLogger());
        PlayerRankStore store = new PlayerRankStore(new File(getDataFolder(), "players.yml"), getLogger());
        store.load();

        this.rankService = new RankService(this, ranksConfig, store);

        getServer().getPluginManager().registerEvents(new PlayerRankListener(rankService), this);

        RankCommand rankCommand = new RankCommand(this, rankService);
        this.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            final Commands commands = event.registrar();
            commands.register(
                    rankCommand.build(),
                    "Verwaltet und zeigt Spielerränge an",
                    List.of("ranks")
            );
        });

        rankService.syncAllOnlinePlayers();

        this.opSyncTask = Bukkit.getScheduler().runTaskTimer(
                this,
                rankService::checkOpChanges,
                OP_SYNC_INTERVAL_TICKS,
                OP_SYNC_INTERVAL_TICKS
        );

        getLogger().info("Ranks v" + getPluginMeta().getVersion()
                + " aktiviert (" + ranksConfig.ranks().size() + " Ränge geladen).");
    }

    @Override
    public void onDisable() {
        if (opSyncTask != null) {
            opSyncTask.cancel();
            opSyncTask = null;
        }
        if (rankService != null) {
            rankService.shutdown();
        }
    }

    public void reloadRanks() {
        reloadConfig();
        rankService.reload(getConfig());
    }

    private void registerPermissions() {
        PluginManager pm = getServer().getPluginManager();
        registerPermission(pm, RankService.PERM_INFO, "Erlaubt das Anzeigen von Spielerrängen", PermissionDefault.TRUE);
        registerPermission(pm, RankService.PERM_LIST, "Erlaubt das Auflisten aller Ränge", PermissionDefault.TRUE);
        registerPermission(pm, RankService.PERM_SET, "Erlaubt das Zuweisen von Rängen", PermissionDefault.OP);
        registerPermission(pm, RankService.PERM_RESET, "Erlaubt das Zurücksetzen von Rängen", PermissionDefault.OP);
        registerPermission(pm, RankService.PERM_RELOAD, "Erlaubt das Neuladen der Ranks-Konfiguration", PermissionDefault.OP);
        registerPermission(pm, RankService.PERM_BYPASS_PROTECTION, "Umgeht den Rang-Schutz bei Moderationsbefehlen", PermissionDefault.OP);
    }

    private void registerPermission(PluginManager pm, String node, String description, PermissionDefault defaultValue) {
        if (pm.getPermission(node) == null) {
            pm.addPermission(new Permission(node, description, defaultValue));
        }
    }
}

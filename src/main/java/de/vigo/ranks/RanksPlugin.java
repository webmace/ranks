package de.vigo.ranks;

import de.vigo.ranks.command.RankCommand;
import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.listener.PlayerRankListener;
import de.vigo.ranks.model.Rank;
import de.vigo.ranks.service.RankService;
import de.vigo.ranks.storage.PlayerRankStore;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    // ------------------------------------------------------------------
    // Oeffentliche API fuer andere Plugins (z. B. FriendsSMP).
    // Nutzt bewusst nur JDK-Typen, damit andere Plugins sie trotz
    // Paper-Classloader-Isolation per Reflection aufrufen koennen.
    // Alle Methoden muessen auf dem Main-Thread aufgerufen werden.
    // ------------------------------------------------------------------

    /** ID des effektiven Rangs (inkl. OP-Sync). */
    public String getEffectiveRankId(UUID uuid, boolean isOp) {
        return rankService.getEffectiveRank(uuid, isOp).id();
    }

    /** Gewicht eines Rangs oder -1, wenn der Rang nicht existiert. */
    public int getRankWeight(String rankId) {
        return rankService.getConfig().findRank(rankId).map(Rank::weight).orElse(-1);
    }

    /** Anzeigename eines Rangs oder null, wenn der Rang nicht existiert. */
    public String getRankDisplayName(String rankId) {
        return rankService.getConfig().findRank(rankId).map(Rank::displayName).orElse(null);
    }

    /** MiniMessage-Prefix eines Rangs oder null, wenn der Rang nicht existiert. */
    public String getRankPrefix(String rankId) {
        return rankService.getConfig().findRank(rankId).map(Rank::rawPrefix).orElse(null);
    }

    /** true, wenn der Rang des Spielers durch seinen OP-Status erzwungen wird. */
    public boolean isRankFromOp(boolean isOp) {
        return rankService.isEffectiveRankFromOp(isOp);
    }

    /**
     * Weist einem Spieler einen Rang zu, speichert ihn und aktualisiert einen
     * Online-Spieler sofort (Permissions, Nametag, Tabliste).
     *
     * @return false, wenn der Rang nicht existiert
     */
    /**
     * Setzt ein Zusatz-Abzeichen (MiniMessage), das vor dem Rang-Prefix in Chat,
     * Tabliste und Join/Quit erscheint. null oder leer entfernt es. Wird nicht
     * gespeichert - das aufrufende Plugin setzt es beim Join neu.
     */
    public void setPlayerTag(UUID uuid, String miniMessageTag) {
        if (uuid == null) {
            return;
        }
        rankService.setTag(uuid, miniMessageTag);
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            rankService.applyToPlayer(online);
        }
    }

    public boolean setPlayerRank(UUID uuid, String name, String rankId) {
        Optional<Rank> rank = rankService.getConfig().findRank(rankId);
        if (uuid == null || rank.isEmpty()) {
            return false;
        }
        rankService.getStore().setRank(uuid, name, rank.get().id());
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            rankService.applyToPlayer(online);
        }
        return true;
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

package de.vigo.ranks.service;

import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.model.Rank;
import de.vigo.ranks.storage.PlayerRankStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zentrale Geschäftslogik für Ränge: Berechnung des effektiven Rangs (inkl. OP-Sync),
 * Permissions, Scoreboard-Teams (Nametag + Tablisten-Sortierung), Chat/Join/Quit-Formatierung
 * sowie Rang-Schutz.
 */
public final class RankService {

    public static final String PERM_INFO = "ranks.info";
    public static final String PERM_LIST = "ranks.list";
    public static final String PERM_SET = "ranks.set";
    public static final String PERM_RESET = "ranks.reset";
    public static final String PERM_RELOAD = "ranks.reload";
    public static final String PERM_BYPASS_PROTECTION = "ranks.bypass-protection";

    private final JavaPlugin plugin;
    private final PlayerRankStore store;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private volatile RanksConfig config;
    private final Map<UUID, PermissionAttachment> attachments = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> lastKnownOpState = new ConcurrentHashMap<>();
    /** Zusatz-Abzeichen vor dem Rang-Prefix (z. B. Premium von FriendsSMP), nur im Speicher. */
    private final Map<UUID, Component> tags = new ConcurrentHashMap<>();

    /** Setzt oder entfernt (null/leer) ein Abzeichen vor dem Rang-Prefix. */
    public void setTag(UUID uuid, String miniMessageTag) {
        if (miniMessageTag == null || miniMessageTag.isBlank()) {
            tags.remove(uuid);
        } else {
            tags.put(uuid, miniMessage.deserialize(miniMessageTag));
        }
    }

    /** Name in Rangfarbe plus Suffix des Rangs (z. B. " [TEAM]"). */
    private Component named(Player player, Rank rank) {
        return Component.text(player.getName(), rank.nameColor()).append(rank.suffixComponent());
    }

    private Component tagged(UUID uuid, Component prefix) {
        Component tag = tags.get(uuid);
        return tag == null ? prefix : tag.append(prefix);
    }

    public record ResolvedTarget(UUID uuid, String name, boolean op, Player onlinePlayer) {}

    public RankService(JavaPlugin plugin, RanksConfig initialConfig, PlayerRankStore store) {
        this.plugin = plugin;
        this.config = initialConfig;
        this.store = store;
    }

    public RanksConfig getConfig() {
        return config;
    }

    public PlayerRankStore getStore() {
        return store;
    }

    /**
     * Bestimmt den effektiven Rang eines Online-Spielers (thread-safe lesbar).
     */
    public Rank getEffectiveRank(Player player) {
        return getEffectiveRank(player.getUniqueId(), player.isOp());
    }

    /**
     * Bestimmt den effektiven Rang anhand von UUID und OP-Status (thread-safe lesbar).
     */
    public Rank getEffectiveRank(UUID uuid, boolean isOp) {
        RanksConfig current = this.config;
        if (current.autoSyncOp() && isOp) {
            return current.opRank();
        }
        Optional<String> assigned = store.getAssignedRankId(uuid);
        if (assigned.isPresent()) {
            Optional<Rank> found = current.findRank(assigned.get());
            if (found.isPresent()) {
                return found.get();
            }
        }
        return current.defaultRank();
    }

    /**
     * Gibt zurück, ob der aktuelle Rang des Spielers automatisch durch seinen OP-Status bestimmt wird.
     */
    public boolean isEffectiveRankFromOp(boolean isOp) {
        return config.autoSyncOp() && isOp;
    }

    /**
     * Löst einen Spielernamen ohne blockierende Mojang-API-Anfragen auf (Online, Paper-Cache oder players.yml).
     */
    public Optional<ResolvedTarget> resolveTarget(String inputName) {
        if (inputName == null || inputName.isBlank()) {
            return Optional.empty();
        }

        Player online = Bukkit.getPlayerExact(inputName);
        if (online != null) {
            return Optional.of(new ResolvedTarget(online.getUniqueId(), online.getName(), online.isOp(), online));
        }

        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(inputName);
        if (cached != null && cached.getUniqueId() != null) {
            String resolvedName = cached.getName() != null ? cached.getName() : inputName;
            return Optional.of(new ResolvedTarget(cached.getUniqueId(), resolvedName, cached.isOp(), cached.getPlayer()));
        }

        Optional<UUID> storedUuid = store.findUuidByName(inputName);
        if (storedUuid.isPresent()) {
            UUID uuid = storedUuid.get();
            OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
            String resolvedName = store.getLastKnownName(uuid)
                    .orElse(offline.getName() != null ? offline.getName() : inputName);
            return Optional.of(new ResolvedTarget(uuid, resolvedName, offline.isOp(), offline.getPlayer()));
        }

        return Optional.empty();
    }

    /**
     * Prüft, ob {@code actor} einen geschützten Moderationsbefehl auf {@code target} anwenden darf.
     */
    public boolean canActOn(Player actor, ResolvedTarget target) {
        RanksConfig current = this.config;
        if (!current.protection().enabled()) {
            return true;
        }
        if (actor.hasPermission(PERM_BYPASS_PROTECTION)) {
            return true;
        }
        Rank actorRank = getEffectiveRank(actor);
        Rank targetRank = getEffectiveRank(target.uuid(), target.op());
        return isWeightStrictlyHigher(actorRank.weight(), targetRank.weight());
    }

    /**
     * Prüft, ob {@code actor} einen geschützten Befehl mit Ziel-Selektor (z. B. {@code @a}) ausführen darf.
     */
    public boolean canActOnAllOnline(Player actor) {
        RanksConfig current = this.config;
        if (!current.protection().enabled() || actor.hasPermission(PERM_BYPASS_PROTECTION)) {
            return true;
        }
        int actorWeight = getEffectiveRank(actor).weight();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(actor.getUniqueId())) {
                continue;
            }
            if (!isWeightStrictlyHigher(actorWeight, getEffectiveRank(other).weight())) {
                return false;
            }
        }
        return true;
    }

    public static boolean isWeightStrictlyHigher(int actorWeight, int targetWeight) {
        return actorWeight > targetWeight;
    }

    /**
     * Wendet Rang-Permissions, Nametag, Tabliste und DisplayName auf einen Online-Spieler an.
     * Muss auf dem Main-Thread ausgeführt werden.
     */
    public void applyToPlayer(Player player) {
        store.recordPlayer(player.getUniqueId(), player.getName());
        lastKnownOpState.put(player.getUniqueId(), player.isOp());

        Rank rank = getEffectiveRank(player);
        applyPermissions(player, rank);
        applyDisplay(player, rank);
    }

    /**
     * Entfernt Attachments und Team-Zuordnungen beim Verlassen des Servers.
     */
    public void cleanupPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        lastKnownOpState.remove(uuid);
        PermissionAttachment attachment = attachments.remove(uuid);
        if (attachment != null) {
            try {
                player.removeAttachment(attachment);
            } catch (IllegalArgumentException ignored) {
                // Attachment war bereits entfernt
            }
        }
        removeFromManagedTeams(Bukkit.getScoreboardManager().getMainScoreboard(), player.getName(), null);
    }

    /**
     * Synchronisiert Scoreboard-Teams und alle aktuell online befindlichen Spieler.
     */
    public void syncAllOnlinePlayers() {
        syncScoreboardTeams();
        for (Player player : Bukkit.getOnlinePlayers()) {
            applyToPlayer(player);
        }
    }

    /**
     * Prüft, ob sich der OP-Status eines Online-Spielers geändert hat, und aktualisiert ihn bei Bedarf.
     */
    public void checkOpChanges() {
        if (!config.autoSyncOp()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean currentOp = player.isOp();
            Boolean previousOp = lastKnownOpState.get(player.getUniqueId());
            if (previousOp == null || previousOp != currentOp) {
                applyToPlayer(player);
            }
        }
    }

    /**
     * Plant einen sofortigen Check im nächsten Tick (z. B. direkt nach /op oder /deop).
     */
    public void scheduleOpCheck() {
        Bukkit.getScheduler().runTask(plugin, this::checkOpChanges);
    }

    /**
     * Lädt Konfiguration und Spielerdaten neu und aktualisiert alle Online-Spieler live.
     */
    public void reload(FileConfiguration freshYaml) {
        this.config = RanksConfig.load(freshYaml, plugin.getLogger());
        this.store.load();
        syncAllOnlinePlayers();
    }

    /**
     * Räumt beim Deaktivieren des Plugins sauber auf.
     */
    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            cleanupPlayer(player);
            player.playerListName(null);
            player.displayName(null);
        }
        attachments.clear();
        lastKnownOpState.clear();
    }

    public Component formatChat(Player player, Component message) {
        RanksConfig current = this.config;
        Rank rank = getEffectiveRank(player);
        return parseMiniMessage(
                current.formats().chat(),
                Placeholder.component("prefix", tagged(player.getUniqueId(), rank.prefixComponent())),
                Placeholder.component("player", named(player, rank)),
                Placeholder.component("message", message)
        );
    }

    public Component formatJoin(Player player) {
        RanksConfig current = this.config;
        Rank rank = getEffectiveRank(player);
        return parseMiniMessage(
                current.formats().join(),
                Placeholder.component("prefix", tagged(player.getUniqueId(), rank.prefixComponent())),
                Placeholder.component("player", named(player, rank))
        );
    }

    public Component formatQuit(Player player) {
        RanksConfig current = this.config;
        Rank rank = getEffectiveRank(player);
        return parseMiniMessage(
                current.formats().quit(),
                Placeholder.component("prefix", tagged(player.getUniqueId(), rank.prefixComponent())),
                Placeholder.component("player", named(player, rank))
        );
    }

    public Component formatTablist(Player player, Rank rank) {
        return parseMiniMessage(
                config.formats().tablist(),
                Placeholder.component("prefix", tagged(player.getUniqueId(), rank.prefixComponent())),
                Placeholder.component("player", named(player, rank))
        );
    }

    public Component parseMiniMessage(String template, TagResolver... resolvers) {
        return miniMessage.deserialize(template, resolvers);
    }

    private void applyPermissions(Player player, Rank rank) {
        UUID uuid = player.getUniqueId();
        PermissionAttachment old = attachments.remove(uuid);
        if (old != null) {
            try {
                player.removeAttachment(old);
            } catch (IllegalArgumentException ignored) {
                // Attachment war bereits entfernt
            }
        }

        PermissionAttachment attachment = player.addAttachment(plugin);
        for (Map.Entry<String, Boolean> entry : rank.resolvedPermissions().entrySet()) {
            attachment.setPermission(entry.getKey(), entry.getValue());
        }
        attachments.put(uuid, attachment);

        player.recalculatePermissions();
        player.updateCommands();
    }

    private void applyDisplay(Player player, Rank rank) {
        RanksConfig current = this.config;
        Scoreboard scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();

        if (current.display().nametag() || current.display().tablist()) {
            Team team = getOrConfigureTeam(scoreboard, rank, current.display().nametag());
            removeFromManagedTeams(scoreboard, player.getName(), team.getName());
            if (!team.hasEntry(player.getName())) {
                team.addEntry(player.getName());
            }
        } else {
            removeFromManagedTeams(scoreboard, player.getName(), null);
        }

        if (current.display().tablist()) {
            player.playerListName(formatTablist(player, rank));
        } else {
            player.playerListName(null);
        }

        player.displayName(tagged(player.getUniqueId(), rank.prefixComponent()).append(named(player, rank)));
    }

    private void syncScoreboardTeams() {
        RanksConfig current = this.config;
        Scoreboard scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();

        Set<String> expectedTeamNames = new HashSet<>();
        if (current.display().nametag() || current.display().tablist()) {
            for (Rank rank : current.ranksByWeightDesc()) {
                Team team = getOrConfigureTeam(scoreboard, rank, current.display().nametag());
                expectedTeamNames.add(team.getName());
            }
        }

        // Veraltete, von diesem Plugin verwaltete Teams entfernen
        for (Team team : Set.copyOf(scoreboard.getTeams())) {
            if (team.getName().startsWith(Rank.TEAM_PREFIX) && !expectedTeamNames.contains(team.getName())) {
                team.unregister();
            }
        }
    }

    private Team getOrConfigureTeam(Scoreboard scoreboard, Rank rank, boolean showNametag) {
        String teamName = rank.teamName();
        Team team = scoreboard.getTeam(teamName);
        if (team == null) {
            team = scoreboard.registerNewTeam(teamName);
        }

        if (showNametag) {
            team.prefix(rank.prefixComponent());
            team.suffix(rank.suffixComponent());
            team.color(rank.nameColor());
        } else {
            team.prefix(Component.empty());
            team.suffix(Component.empty());
            team.color(null);
        }
        return team;
    }

    private void removeFromManagedTeams(Scoreboard scoreboard, String entry, String keepTeamName) {
        for (Team team : scoreboard.getTeams()) {
            if (!team.getName().startsWith(Rank.TEAM_PREFIX)) {
                continue;
            }
            if (keepTeamName != null && team.getName().equals(keepTeamName)) {
                continue;
            }
            if (team.hasEntry(entry)) {
                team.removeEntry(entry);
            }
        }
    }
}

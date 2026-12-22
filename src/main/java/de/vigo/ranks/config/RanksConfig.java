package de.vigo.ranks.config;

import de.vigo.ranks.model.Rank;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Unveränderlicher Snapshot der geparsten {@code config.yml}.
 */
public record RanksConfig(
        String defaultRankId,
        String opRankId,
        boolean autoSyncOp,
        DisplaySettings display,
        FormatSettings formats,
        ProtectionSettings protection,
        Map<String, Rank> ranks,
        List<Rank> ranksByWeightDesc
) {
    public record DisplaySettings(
            boolean nametag,
            boolean tablist,
            boolean chat,
            boolean joinQuit
    ) {}

    public record FormatSettings(
            String chat,
            String tablist,
            String join,
            String quit
    ) {}

    public record ProtectionSettings(
            boolean enabled,
            Set<String> protectedCommands,
            String deniedMessage
    ) {}

    public Rank defaultRank() {
        return ranks.get(defaultRankId);
    }

    public Rank opRank() {
        return ranks.get(opRankId);
    }

    public Optional<Rank> findRank(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(ranks.get(id.toLowerCase(Locale.ROOT)));
    }

    public static RanksConfig load(FileConfiguration yaml, Logger logger) {
        MiniMessage miniMessage = MiniMessage.miniMessage();

        DisplaySettings display = new DisplaySettings(
                yaml.getBoolean("display.nametag", true),
                yaml.getBoolean("display.tablist", true),
                yaml.getBoolean("display.chat", true),
                yaml.getBoolean("display.join-quit", true)
        );

        FormatSettings formats = new FormatSettings(
                yaml.getString("formats.chat", "<prefix><player><dark_gray>: <white><message>"),
                yaml.getString("formats.tablist", "<prefix><player>"),
                yaml.getString("formats.join", "<green>+ <prefix><player> <gray>hat den Server betreten."),
                yaml.getString("formats.quit", "<red>- <prefix><player> <gray>hat den Server verlassen.")
        );

        boolean protectionEnabled = yaml.getBoolean("rank-protection.enabled", true);
        Set<String> protectedCommands = new LinkedHashSet<>();
        for (String cmd : yaml.getStringList("rank-protection.protected-commands")) {
            String normalized = normalizeCommandName(cmd);
            if (!normalized.isEmpty()) {
                protectedCommands.add(normalized);
            }
        }
        if (protectedCommands.isEmpty() && protectionEnabled) {
            protectedCommands.addAll(List.of("ban", "ban-ip", "kick", "pardon", "pardon-ip"));
        }
        String deniedMessage = yaml.getString(
                "rank-protection.denied-message",
                "<red>Du kannst diesen Befehl nicht auf Spieler mit gleichem oder höherem Rang anwenden."
        );
        ProtectionSettings protection = new ProtectionSettings(
                protectionEnabled,
                Collections.unmodifiableSet(protectedCommands),
                deniedMessage
        );

        Map<String, RawRank> rawRanks = new LinkedHashMap<>();
        ConfigurationSection ranksSection = yaml.getConfigurationSection("ranks");
        if (ranksSection != null) {
            for (String key : ranksSection.getKeys(false)) {
                ConfigurationSection section = ranksSection.getConfigurationSection(key);
                if (section == null) {
                    continue;
                }
                String id = key.toLowerCase(Locale.ROOT).trim();
                if (id.isEmpty()) {
                    continue;
                }

                String displayName = section.getString("display-name", capitalize(id));
                String rawPrefix = section.getString("prefix", "<gray>[" + displayName + "] <white>");
                String colorName = section.getString("name-color", "white");
                NamedTextColor nameColor = parseNamedColor(colorName, id, logger);
                int weight = section.getInt("weight", 10);
                String rawSuffix = section.getString("suffix", "");

                List<String> inherits = new ArrayList<>();
                for (String parent : section.getStringList("inherits")) {
                    String normalizedParent = parent.toLowerCase(Locale.ROOT).trim();
                    if (!normalizedParent.isEmpty()) {
                        inherits.add(normalizedParent);
                    }
                }

                List<String> permissions = new ArrayList<>();
                for (String perm : section.getStringList("permissions")) {
                    String trimmed = perm.trim();
                    if (!trimmed.isEmpty()) {
                        permissions.add(trimmed);
                    }
                }

                rawRanks.put(id, new RawRank(
                        id,
                        displayName,
                        rawPrefix,
                        miniMessage.deserialize(rawPrefix),
                        nameColor,
                        weight,
                        List.copyOf(inherits),
                        List.copyOf(permissions),
                        rawSuffix.isEmpty() ? Component.empty() : miniMessage.deserialize(rawSuffix)
                ));
            }
        }

        if (rawRanks.isEmpty()) {
            logger.warning("Keine Ränge in config.yml gefunden! Erstelle Notfall-Rang 'player'.");
            String fallbackPrefix = "<gray>[Player] <white>";
            rawRanks.put("player", new RawRank(
                    "player",
                    "Player",
                    fallbackPrefix,
                    miniMessage.deserialize(fallbackPrefix),
                    NamedTextColor.WHITE,
                    10,
                    List.of(),
                    List.of("ranks.info", "ranks.list"),
                    Component.empty()
            ));
        }

        Map<String, Map<String, Boolean>> resolvedCache = new HashMap<>();
        Map<String, Rank> finalRanks = new LinkedHashMap<>();
        for (RawRank raw : rawRanks.values()) {
            Map<String, Boolean> resolvedPerms = resolvePermissions(
                    raw.id(),
                    rawRanks,
                    resolvedCache,
                    new LinkedHashSet<>(),
                    logger
            );
            finalRanks.put(raw.id(), new Rank(
                    raw.id(),
                    raw.displayName(),
                    raw.rawPrefix(),
                    raw.prefixComponent(),
                    raw.nameColor(),
                    raw.weight(),
                    raw.inherits(),
                    raw.directPermissions(),
                    Collections.unmodifiableMap(resolvedPerms),
                    raw.suffixComponent()
            ));
        }

        List<Rank> sortedByWeight = finalRanks.values().stream()
                .sorted(Comparator.comparingInt(Rank::weight).reversed().thenComparing(Rank::id))
                .toList();

        String configuredDefault = yaml.getString("default-rank", "player").toLowerCase(Locale.ROOT).trim();
        if (!finalRanks.containsKey(configuredDefault)) {
            String fallback = sortedByWeight.getLast().id();
            logger.warning("default-rank '" + configuredDefault + "' existiert nicht. Nutze stattdessen '" + fallback + "'.");
            configuredDefault = fallback;
        }

        String configuredOp = yaml.getString("op-rank", "owner").toLowerCase(Locale.ROOT).trim();
        if (!finalRanks.containsKey(configuredOp)) {
            String fallback = sortedByWeight.getFirst().id();
            logger.warning("op-rank '" + configuredOp + "' existiert nicht. Nutze stattdessen '" + fallback + "'.");
            configuredOp = fallback;
        }

        boolean autoSyncOp = yaml.getBoolean("auto-sync-op", true);

        return new RanksConfig(
                configuredDefault,
                configuredOp,
                autoSyncOp,
                display,
                formats,
                protection,
                Collections.unmodifiableMap(finalRanks),
                sortedByWeight
        );
    }

    private static Map<String, Boolean> resolvePermissions(
            String rankId,
            Map<String, RawRank> allRanks,
            Map<String, Map<String, Boolean>> cache,
            Set<String> visiting,
            Logger logger
    ) {
        Map<String, Boolean> cached = cache.get(rankId);
        if (cached != null) {
            return cached;
        }

        RawRank raw = allRanks.get(rankId);
        if (raw == null) {
            return Map.of();
        }

        if (!visiting.add(rankId)) {
            logger.warning("Zyklische Rang-Vererbung erkannt bei '" + rankId + "' (Kette: " + visiting + "). Zyklus wird übersprungen.");
            return Map.of();
        }

        Map<String, Boolean> resolved = new LinkedHashMap<>();

        // Zuerst geerbte Permissions laden, damit eigene Einträge sie überschreiben können
        for (String parentId : raw.inherits()) {
            if (!allRanks.containsKey(parentId)) {
                logger.warning("Rang '" + rankId + "' erbt von unbekanntem Rang '" + parentId + "'.");
                continue;
            }
            if (visiting.contains(parentId)) {
                logger.warning("Zyklische Rang-Vererbung erkannt: '" + rankId + "' -> '" + parentId + "'. Übersprungen.");
                continue;
            }
            Map<String, Boolean> parentPerms = resolvePermissions(parentId, allRanks, cache, visiting, logger);
            resolved.putAll(parentPerms);
        }

        // Eigene Permissions anwenden (führendes "-" negiert eine Permission)
        for (String entry : raw.directPermissions()) {
            if (entry.startsWith("-") && entry.length() > 1) {
                resolved.put(entry.substring(1).trim(), false);
            } else {
                resolved.put(entry, true);
            }
        }

        visiting.remove(rankId);
        cache.put(rankId, resolved);
        return resolved;
    }

    private static NamedTextColor parseNamedColor(String colorName, String rankId, Logger logger) {
        if (colorName == null || colorName.isBlank()) {
            return NamedTextColor.WHITE;
        }
        NamedTextColor color = NamedTextColor.NAMES.value(colorName.toLowerCase(Locale.ROOT).trim());
        if (color == null) {
            logger.warning("Unbekannte name-color '" + colorName + "' bei Rang '" + rankId + "'. Nutze 'white'.");
            return NamedTextColor.WHITE;
        }
        return color;
    }

    public static String normalizeCommandName(String raw) {
        if (raw == null) {
            return "";
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        int colonIdx = normalized.indexOf(':');
        if (colonIdx >= 0 && colonIdx + 1 < normalized.length()) {
            normalized = normalized.substring(colonIdx + 1);
        }
        return normalized;
    }

    private static String capitalize(String value) {
        if (value.isEmpty()) {
            return value;
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private record RawRank(
            String id,
            String displayName,
            String rawPrefix,
            Component prefixComponent,
            NamedTextColor nameColor,
            int weight,
            List<String> inherits,
            List<String> directPermissions,
            Component suffixComponent
    ) {}
}

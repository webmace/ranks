package de.vigo.ranks.storage;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-sichere UUID-basierte Speicherung der Spieler-Ränge in {@code players.yml}.
 * Speichert zusätzlich den zuletzt bekannten Spielernamen für Offline-Lookup und Tab-Vervollständigung.
 */
public final class PlayerRankStore {

    private final File file;
    private final Logger logger;

    private final Map<UUID, String> uuidToRank = new ConcurrentHashMap<>();
    private final Map<UUID, String> uuidToName = new ConcurrentHashMap<>();
    private final Map<String, UUID> lowerNameToUuid = new ConcurrentHashMap<>();

    public PlayerRankStore(File file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public synchronized void load() {
        uuidToRank.clear();
        uuidToName.clear();
        lowerNameToUuid.clear();

        if (!file.exists()) {
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection playersSection = yaml.getConfigurationSection("players");
        if (playersSection == null) {
            return;
        }

        for (String uuidStr : playersSection.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException ex) {
                logger.warning("Ungültige UUID in players.yml übersprungen: " + uuidStr);
                continue;
            }

            ConfigurationSection entry = playersSection.getConfigurationSection(uuidStr);
            if (entry == null) {
                continue;
            }

            String rank = entry.getString("rank");
            if (rank != null && !rank.isBlank()) {
                uuidToRank.put(uuid, rank.toLowerCase(Locale.ROOT).trim());
            }

            String name = entry.getString("name");
            if (name != null && !name.isBlank()) {
                uuidToName.put(uuid, name);
                lowerNameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
            }
        }
    }

    public synchronized void save() {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            logger.warning("Konnte Plugin-Verzeichnis nicht erstellen: " + parent.getAbsolutePath());
        }

        YamlConfiguration yaml = new YamlConfiguration();
        Set<UUID> allUuids = new TreeSet<>();
        allUuids.addAll(uuidToRank.keySet());
        allUuids.addAll(uuidToName.keySet());

        for (UUID uuid : allUuids) {
            String basePath = "players." + uuid;
            String name = uuidToName.get(uuid);
            String rank = uuidToRank.get(uuid);

            if (name == null && rank == null) {
                continue;
            }
            if (name != null) {
                yaml.set(basePath + ".name", name);
            }
            if (rank != null) {
                yaml.set(basePath + ".rank", rank);
            }
        }

        try {
            yaml.save(file);
        } catch (IOException ex) {
            logger.log(Level.SEVERE, "Konnte players.yml nicht speichern!", ex);
        }
    }

    public synchronized void recordPlayer(UUID uuid, String name) {
        if (uuid == null || name == null || name.isBlank()) {
            return;
        }
        String previousName = uuidToName.get(uuid);
        if (name.equals(previousName)) {
            return;
        }
        if (previousName != null) {
            lowerNameToUuid.remove(previousName.toLowerCase(Locale.ROOT), uuid);
        }
        uuidToName.put(uuid, name);
        lowerNameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
        save();
    }

    public Optional<String> getAssignedRankId(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(uuidToRank.get(uuid));
    }

    public synchronized void setRank(UUID uuid, String name, String rankId) {
        if (uuid == null || rankId == null || rankId.isBlank()) {
            return;
        }
        uuidToRank.put(uuid, rankId.toLowerCase(Locale.ROOT).trim());
        if (name != null && !name.isBlank()) {
            String previousName = uuidToName.get(uuid);
            if (previousName != null && !previousName.equals(name)) {
                lowerNameToUuid.remove(previousName.toLowerCase(Locale.ROOT), uuid);
            }
            uuidToName.put(uuid, name);
            lowerNameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
        }
        save();
    }

    public synchronized boolean resetRank(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        boolean removed = uuidToRank.remove(uuid) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    public Optional<UUID> findUuidByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(lowerNameToUuid.get(name.toLowerCase(Locale.ROOT)));
    }

    public Optional<String> getLastKnownName(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(uuidToName.get(uuid));
    }

    public Set<String> getKnownPlayerNames() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(uuidToName.values());
        return names;
    }
}

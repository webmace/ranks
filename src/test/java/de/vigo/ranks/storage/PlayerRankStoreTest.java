package de.vigo.ranks.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerRankStoreTest {

    private static final Logger LOGGER = Logger.getLogger("PlayerRankStoreTest");

    @Test
    void persistsAndReloadsRanksAndNameChanges(@TempDir Path tempDir) {
        File file = tempDir.resolve("players.yml").toFile();
        UUID playerUuid = UUID.randomUUID();

        PlayerRankStore store = new PlayerRankStore(file, LOGGER);
        store.setRank(playerUuid, "Steve", "admin");
        assertEquals(Optional.of("admin"), store.getAssignedRankId(playerUuid));
        assertEquals(Optional.of(playerUuid), store.findUuidByName("steve"));

        // Namensänderung aktualisiert Lookup sauber
        store.recordPlayer(playerUuid, "Alex");
        assertTrue(store.findUuidByName("Steve").isEmpty());
        assertEquals(Optional.of(playerUuid), store.findUuidByName("ALEX"));

        // Nach Reload aus Datei müssen Rang & aktueller Name erhalten bleiben
        PlayerRankStore reloaded = new PlayerRankStore(file, LOGGER);
        reloaded.load();
        assertEquals(Optional.of("admin"), reloaded.getAssignedRankId(playerUuid));
        assertEquals(Optional.of("Alex"), reloaded.getLastKnownName(playerUuid));
        assertEquals(Optional.of(playerUuid), reloaded.findUuidByName("alex"));

        // Reset entfernt den Rang, behält aber den Spielernamen im Cache
        assertTrue(reloaded.resetRank(playerUuid));
        assertFalse(reloaded.resetRank(playerUuid));
        assertTrue(reloaded.getAssignedRankId(playerUuid).isEmpty());
        assertEquals(Optional.of("Alex"), reloaded.getLastKnownName(playerUuid));
    }
}

package de.vigo.ranks.service;

import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.storage.PlayerRankStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RankServiceLogicTest {

    private static final Logger LOGGER = Logger.getLogger("RankServiceLogicTest");

    @Test
    void resolvesEffectiveRankWithOpSyncAndFallback(@TempDir Path tempDir) {
        InputStream stream = getClass().getClassLoader().getResourceAsStream("config.yml");
        assertNotNull(stream);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new InputStreamReader(stream, StandardCharsets.UTF_8)
        );
        RanksConfig config = RanksConfig.load(yaml, LOGGER);
        PlayerRankStore store = new PlayerRankStore(tempDir.resolve("players.yml").toFile(), LOGGER);

        RankService service = new RankService(null, config, store);
        UUID uuid = UUID.randomUUID();

        // Standardmäßig: player
        assertEquals("player", service.getEffectiveRank(uuid, false).id());
        assertFalse(service.isEffectiveRankFromOp(false));

        // Als OP: automatisch owner
        assertEquals("owner", service.getEffectiveRank(uuid, true).id());
        assertTrue(service.isEffectiveRankFromOp(true));

        // Zugewiesener Rang: admin; als OP weiterhin owner, nach Deop wieder admin
        store.setRank(uuid, "ModeratorMax", "admin");
        assertEquals("owner", service.getEffectiveRank(uuid, true).id());
        assertEquals("admin", service.getEffectiveRank(uuid, false).id());

        // Unbekannter gespeicherter Rang fällt sicher auf default-rank zurück
        store.setRank(uuid, "ModeratorMax", "geloeschter_rang");
        assertEquals("player", service.getEffectiveRank(uuid, false).id());
    }

    @Test
    void weightHierarchyProtectionBlocksEqualOrHigherTargets() {
        // Admin (50) gegen Player (10) -> erlaubt
        assertTrue(RankService.isWeightStrictlyHigher(50, 10));
        // Admin (50) gegen Admin (50) -> blockiert
        assertFalse(RankService.isWeightStrictlyHigher(50, 50));
        // Admin (50) gegen Owner (100) -> blockiert
        assertFalse(RankService.isWeightStrictlyHigher(50, 100));
        // Owner (100) gegen Admin (50) -> erlaubt
        assertTrue(RankService.isWeightStrictlyHigher(100, 50));
    }
}

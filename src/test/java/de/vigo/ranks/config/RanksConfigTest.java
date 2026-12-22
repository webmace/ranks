package de.vigo.ranks.config;

import de.vigo.ranks.model.Rank;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RanksConfigTest {

    private static final Logger LOGGER = Logger.getLogger("RanksConfigTest");

    @Test
    void loadsDefaultBundledConfigWithInheritanceAndSorting() {
        InputStream stream = getClass().getClassLoader().getResourceAsStream("config.yml");
        assertNotNull(stream, "Standard config.yml muss in den Ressourcen vorhanden sein");

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new InputStreamReader(stream, StandardCharsets.UTF_8)
        );
        RanksConfig config = RanksConfig.load(yaml, LOGGER);

        assertEquals("player", config.defaultRankId());
        assertEquals("owner", config.opRankId());
        assertTrue(config.autoSyncOp());
        assertTrue(config.display().nametag());
        assertTrue(config.display().tablist());
        assertTrue(config.display().chat());
        assertTrue(config.display().joinQuit());
        assertTrue(config.protection().enabled());

        // Sortierung absteigend nach Gewicht: owner -> admin -> modplus -> mod -> sup -> kaiser -> mythos -> titan -> held -> legende -> mvpplus -> mvp -> vipplus -> vip -> player
        List<String> order = config.ranksByWeightDesc().stream().map(Rank::id).toList();
        assertEquals(List.of("owner", "admin", "modplus", "mod", "sup", "kaiser", "mythos", "titan", "held",
                "legende", "mvpplus", "mvp", "vipplus", "vip", "player"), order);

        Rank player = config.findRank("player").orElseThrow();
        Rank mvp = config.findRank("mvp").orElseThrow();
        Rank legende = config.findRank("legende").orElseThrow();
        Rank admin = config.findRank("admin").orElseThrow();
        Rank owner = config.findRank("owner").orElseThrow();

        // Tablisten-Teamnamen müssen alphabetisch exakt die Gewicht-Reihenfolge abbilden
        assertTrue(owner.teamName().compareTo(admin.teamName()) < 0);
        assertTrue(admin.teamName().compareTo(legende.teamName()) < 0);
        assertTrue(legende.teamName().compareTo(mvp.teamName()) < 0);
        assertTrue(mvp.teamName().compareTo(player.teamName()) < 0);

        // Permissions-Vererbung prüfen
        assertFalse(player.resolvedPermissions().getOrDefault("minecraft.command.ban", false));
        assertTrue(mvp.resolvedPermissions().getOrDefault("ranks.info", false));
        assertFalse(mvp.resolvedPermissions().getOrDefault("minecraft.command.ban", false));
        assertTrue(admin.resolvedPermissions().getOrDefault("minecraft.command.ban", false));
        assertTrue(admin.resolvedPermissions().getOrDefault("ranks.info", false));
        assertFalse(admin.resolvedPermissions().getOrDefault("ranks.set", false));
        assertFalse(admin.resolvedPermissions().getOrDefault("friendssmp.admin", false));

        assertTrue(owner.resolvedPermissions().getOrDefault("minecraft.command.ban", false));
        assertTrue(owner.resolvedPermissions().getOrDefault("ranks.set", false));
        assertTrue(owner.resolvedPermissions().getOrDefault("ranks.bypass-protection", false));
        assertTrue(owner.resolvedPermissions().getOrDefault("friendssmp.admin", false));
        assertEquals(NamedTextColor.GOLD, owner.nameColor());
    }

    @Test
    void handlesNegatedPermissionsAndInheritanceCyclesSafely() throws Exception {
        String yamlText = """
                default-rank: a
                op-rank: b
                ranks:
                  a:
                    weight: 10
                    inherits: [b]
                    permissions:
                      - "example.shared"
                      - "example.onlya"
                  b:
                    weight: 20
                    inherits: [a]
                    permissions:
                      - "-example.shared"
                      - "example.onlyb"
                """;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(yamlText);

        RanksConfig config = RanksConfig.load(yaml, LOGGER);

        Rank rankA = config.findRank("a").orElseThrow();
        Rank rankB = config.findRank("b").orElseThrow();

        // Kein StackOverflow und b negiert example.shared
        assertTrue(rankA.resolvedPermissions().get("example.onlya"));
        assertTrue(rankB.resolvedPermissions().get("example.onlyb"));
        assertFalse(rankB.resolvedPermissions().get("example.shared"));
    }

    @Test
    void normalizesNamespacedAndSlashedCommands() {
        assertEquals("ban", RanksConfig.normalizeCommandName("/ban"));
        assertEquals("ban", RanksConfig.normalizeCommandName("/minecraft:ban"));
        assertEquals("kick", RanksConfig.normalizeCommandName("bukkit:KICK"));
        assertEquals("pardon-ip", RanksConfig.normalizeCommandName("  /Minecraft:Pardon-IP "));
    }
}

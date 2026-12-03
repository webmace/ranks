package de.vigo.ranks.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import de.vigo.ranks.RanksPlugin;
import de.vigo.ranks.config.RanksConfig;
import de.vigo.ranks.model.Rank;
import de.vigo.ranks.service.RankService;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

/**
 * Brigadier-Befehl {@code /rank} (Alias: {@code /ranks}) mit Tab-Vervollständigung.
 *
 * <ul>
 *   <li>{@code /rank [info [spieler]]} - Zeigt den eigenen oder fremden Rang an</li>
 *   <li>{@code /rank list} - Listet alle konfigurierten Ränge auf</li>
 *   <li>{@code /rank set <spieler> <rang>} - Weist einem Online- oder Offline-Spieler einen Rang zu</li>
 *   <li>{@code /rank reset <spieler>} - Setzt einen Spieler auf den Standard-Rang zurück</li>
 *   <li>{@code /rank reload} - Lädt config.yml und players.yml ohne Neustart neu</li>
 * </ul>
 */
public final class RankCommand {

    private final RanksPlugin plugin;
    private final RankService rankService;

    public RankCommand(RanksPlugin plugin, RankService rankService) {
        this.plugin = plugin;
        this.rankService = rankService;
    }

    public LiteralCommandNode<CommandSourceStack> build() {
        return Commands.literal("rank")
                .executes(ctx -> executeSelfInfo(ctx.getSource().getSender()))
                .then(Commands.literal("info")
                        .requires(src -> src.getSender().hasPermission(RankService.PERM_INFO))
                        .executes(ctx -> executeSelfInfo(ctx.getSource().getSender()))
                        .then(Commands.argument("spieler", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestPlayers(builder))
                                .executes(ctx -> executeTargetInfo(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "spieler")
                                ))
                        )
                )
                .then(Commands.literal("list")
                        .requires(src -> src.getSender().hasPermission(RankService.PERM_LIST))
                        .executes(ctx -> executeList(ctx.getSource().getSender()))
                )
                .then(Commands.literal("set")
                        .requires(src -> src.getSender().hasPermission(RankService.PERM_SET))
                        .then(Commands.argument("spieler", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestPlayers(builder))
                                .then(Commands.argument("rang", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestRanks(builder))
                                        .executes(ctx -> executeSet(
                                                ctx.getSource().getSender(),
                                                StringArgumentType.getString(ctx, "spieler"),
                                                StringArgumentType.getString(ctx, "rang")
                                        ))
                                )
                        )
                )
                .then(Commands.literal("reset")
                        .requires(src -> src.getSender().hasPermission(RankService.PERM_RESET))
                        .then(Commands.argument("spieler", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestPlayers(builder))
                                .executes(ctx -> executeReset(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "spieler")
                                ))
                        )
                )
                .then(Commands.literal("reload")
                        .requires(src -> src.getSender().hasPermission(RankService.PERM_RELOAD))
                        .executes(ctx -> executeReload(ctx.getSource().getSender()))
                )
                .build();
    }

    private int executeSelfInfo(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<gold>Ranks-Befehle: <white>/rank info <Spieler>, /rank list, /rank set <Spieler> <Rang>, /rank reset <Spieler>, /rank reload"
            ));
            return Command.SINGLE_SUCCESS;
        }
        sendRankInfo(sender, new RankService.ResolvedTarget(player.getUniqueId(), player.getName(), player.isOp(), player));
        return Command.SINGLE_SUCCESS;
    }

    private int executeTargetInfo(CommandSender sender, String targetName) {
        Optional<RankService.ResolvedTarget> targetOpt = rankService.resolveTarget(targetName);
        if (targetOpt.isEmpty()) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<red>Spieler <white><name></white> wurde nicht gefunden (muss mindestens einmal auf dem Server gewesen sein).",
                    Placeholder.unparsed("name", targetName)
            ));
            return 0;
        }
        sendRankInfo(sender, targetOpt.get());
        return Command.SINGLE_SUCCESS;
    }

    private void sendRankInfo(CommandSender sender, RankService.ResolvedTarget target) {
        Rank effective = rankService.getEffectiveRank(target.uuid(), target.op());
        Optional<String> storedId = rankService.getStore().getAssignedRankId(target.uuid());
        boolean fromOp = rankService.isEffectiveRankFromOp(target.op());

        sender.sendMessage(rankService.parseMiniMessage(
                "<gold>Rang-Info für <white><name></white>:",
                Placeholder.unparsed("name", target.name())
        ));
        sender.sendMessage(rankService.parseMiniMessage(
                " <gray>• Aktueller Rang: <prefix><white>(<id>, Gewicht: <weight>)",
                Placeholder.component("prefix", effective.prefixComponent()),
                Placeholder.unparsed("id", effective.id()),
                Placeholder.unparsed("weight", String.valueOf(effective.weight()))
        ));

        if (fromOp) {
            String fallbackText = storedId.orElse(rankService.getConfig().defaultRankId());
            sender.sendMessage(rankService.parseMiniMessage(
                    " <gray>• Quelle: <gold>OP-Status <gray>(Fallback bei Deop: <white><fallback></white>)",
                    Placeholder.unparsed("fallback", fallbackText)
            ));
        } else if (storedId.isPresent()) {
            sender.sendMessage(rankService.parseMiniMessage(
                    " <gray>• Quelle: <green>Zugewiesen"
            ));
        } else {
            sender.sendMessage(rankService.parseMiniMessage(
                    " <gray>• Quelle: <gray>Standard-Rang"
            ));
        }
    }

    private int executeList(CommandSender sender) {
        RanksConfig config = rankService.getConfig();
        sender.sendMessage(rankService.parseMiniMessage(
                "<gold>Verfügbare Ränge (<count>):",
                Placeholder.unparsed("count", String.valueOf(config.ranksByWeightDesc().size()))
        ));

        for (Rank rank : config.ranksByWeightDesc()) {
            String inheritsText = rank.inherits().isEmpty()
                    ? ""
                    : " <dark_gray>| <gray>erbt: <white>" + String.join(", ", rank.inherits());
            sender.sendMessage(rankService.parseMiniMessage(
                    " <gray>• <prefix><white><id> <dark_gray>(<gray>Gewicht: <white><weight></white>" + inheritsText + "<dark_gray>)",
                    Placeholder.component("prefix", rank.prefixComponent()),
                    Placeholder.unparsed("id", rank.id()),
                    Placeholder.unparsed("weight", String.valueOf(rank.weight()))
            ));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int executeSet(CommandSender sender, String targetName, String rankId) {
        Optional<Rank> rankOpt = rankService.getConfig().findRank(rankId);
        if (rankOpt.isEmpty()) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<red>Unbekannter Rang <white><rank></white>. Nutze <yellow>/rank list</yellow> für alle Ränge.",
                    Placeholder.unparsed("rank", rankId)
            ));
            return 0;
        }

        Optional<RankService.ResolvedTarget> targetOpt = rankService.resolveTarget(targetName);
        if (targetOpt.isEmpty()) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<red>Spieler <white><name></white> wurde nicht gefunden (muss mindestens einmal auf dem Server gewesen sein).",
                    Placeholder.unparsed("name", targetName)
            ));
            return 0;
        }

        Rank newRank = rankOpt.get();
        RankService.ResolvedTarget target = targetOpt.get();

        // Schutz: Nicht-Bypass-Spieler dürfen keinen höheren Rang vergeben als ihren eigenen
        if (sender instanceof Player actor && !actor.hasPermission(RankService.PERM_BYPASS_PROTECTION)) {
            Rank actorRank = rankService.getEffectiveRank(actor);
            if (newRank.weight() > actorRank.weight()) {
                sender.sendMessage(rankService.parseMiniMessage(
                        "<red>Du kannst keinen Rang vergeben, der höher ist als dein eigener."
                ));
                return 0;
            }
        }

        rankService.getStore().setRank(target.uuid(), target.name(), newRank.id());

        if (target.onlinePlayer() != null) {
            rankService.applyToPlayer(target.onlinePlayer());
            target.onlinePlayer().sendMessage(rankService.parseMiniMessage(
                    "<green>Dein Rang wurde auf <prefix><white><display></white> <green>gesetzt.",
                    Placeholder.component("prefix", newRank.prefixComponent()),
                    Placeholder.unparsed("display", newRank.displayName())
            ));
        }

        sender.sendMessage(rankService.parseMiniMessage(
                "<green>Rang von <white><player></white> wurde auf <prefix><white><display></white> <green>gesetzt.",
                Placeholder.unparsed("player", target.name()),
                Placeholder.component("prefix", newRank.prefixComponent()),
                Placeholder.unparsed("display", newRank.displayName())
        ));

        if (rankService.isEffectiveRankFromOp(target.op()) && !newRank.id().equals(rankService.getConfig().opRankId())) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<yellow>Hinweis: <white><player></white> ist aktuell OP und behält daher den Rang <gold><op_rank></gold>, bis OP entfernt wird.",
                    Placeholder.unparsed("player", target.name()),
                    Placeholder.unparsed("op_rank", rankService.getConfig().opRankId())
            ));
        }

        return Command.SINGLE_SUCCESS;
    }

    private int executeReset(CommandSender sender, String targetName) {
        Optional<RankService.ResolvedTarget> targetOpt = rankService.resolveTarget(targetName);
        if (targetOpt.isEmpty()) {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<red>Spieler <white><name></white> wurde nicht gefunden.",
                    Placeholder.unparsed("name", targetName)
            ));
            return 0;
        }

        RankService.ResolvedTarget target = targetOpt.get();
        boolean hadCustomRank = rankService.getStore().resetRank(target.uuid());

        if (target.onlinePlayer() != null) {
            rankService.applyToPlayer(target.onlinePlayer());
        }

        if (hadCustomRank) {
            Rank effective = rankService.getEffectiveRank(target.uuid(), target.op());
            sender.sendMessage(rankService.parseMiniMessage(
                    "<green>Zugewiesener Rang von <white><player></white> wurde zurückgesetzt. Aktueller Rang: <prefix><white><id></white>.",
                    Placeholder.unparsed("player", target.name()),
                    Placeholder.component("prefix", effective.prefixComponent()),
                    Placeholder.unparsed("id", effective.id())
            ));
        } else {
            sender.sendMessage(rankService.parseMiniMessage(
                    "<yellow><white><player></white> hatte keinen manuell zugewiesenen Rang.",
                    Placeholder.unparsed("player", target.name())
            ));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int executeReload(CommandSender sender) {
        plugin.reloadRanks();
        sender.sendMessage(rankService.parseMiniMessage(
                "<green>Ranks-Konfiguration (<count> Ränge) erfolgreich neu geladen und auf alle Online-Spieler angewendet.",
                Placeholder.unparsed("count", String.valueOf(rankService.getConfig().ranks().size()))
        ));
        return Command.SINGLE_SUCCESS;
    }

    private CompletableFuture<Suggestions> suggestPlayers(SuggestionsBuilder builder) {
        String remaining = builder.getRemainingLowerCase();
        Set<String> candidates = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Player online : Bukkit.getOnlinePlayers()) {
            candidates.add(online.getName());
        }
        candidates.addAll(rankService.getStore().getKnownPlayerNames());

        for (String name : candidates) {
            if (name.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(name);
            }
        }
        return builder.buildFuture();
    }

    private CompletableFuture<Suggestions> suggestRanks(SuggestionsBuilder builder) {
        String remaining = builder.getRemainingLowerCase();
        for (Rank rank : rankService.getConfig().ranksByWeightDesc()) {
            if (rank.id().startsWith(remaining)) {
                builder.suggest(rank.id());
            }
        }
        return builder.buildFuture();
    }
}

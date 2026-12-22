package de.vigo.ranks.model;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Unveränderliche Definition eines Rangs inklusive aufgelöster Berechtigungen.
 * {@code suffixComponent} steht rechts hinter dem Namen (z. B. " [TEAM]"), leer = keiner.
 */
public record Rank(
        String id,
        String displayName,
        String rawPrefix,
        Component prefixComponent,
        NamedTextColor nameColor,
        int weight,
        List<String> inherits,
        List<String> directPermissions,
        Map<String, Boolean> resolvedPermissions,
        Component suffixComponent
) {
    public static final String TEAM_PREFIX = "r_";
    private static final int MAX_WEIGHT = 99_999;

    /**
     * Erzeugt einen deterministischen Scoreboard-Teamnamen, der die Tabliste
     * absteigend nach {@link #weight()} sortiert (höheres Gewicht = weiter oben).
     */
    public String teamName() {
        int clamped = Math.clamp(weight, 0, MAX_WEIGHT);
        int inverted = MAX_WEIGHT - clamped;
        String sanitized = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (sanitized.isEmpty()) {
            sanitized = "rank";
        }
        if (sanitized.length() > 20) {
            sanitized = sanitized.substring(0, 20);
        }
        return String.format(Locale.ROOT, "%s%05d_%s", TEAM_PREFIX, inverted, sanitized);
    }
}

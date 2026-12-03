# Ranks (Paper 26.2 Plugin)

Ein leichtgewichtiges, vollständig konfigurierbares Rang-Plugin für **Minecraft / Paper 26.2** (inkl. Purpur, Java 25).

## Funktionen

- **Anzeige an allen Stellen**:
  - **Über dem Kopf (Nametag)** über Scoreboard-Teams (Prefix + Namensfarbe)
  - **In der Tabliste** inklusive automatischer Sortierung nach Rang-Gewicht (`Owner` → `Admin` → `Player`)
  - **Im Chat** mit MiniMessage-Formatierung
  - **In Join- & Quit-Nachrichten**
- **Standard-Ränge**:
  - `player` (Standard für alle Spieler – alle regulären Vanilla-Aktionen sind erlaubt)
  - `admin` (erbt von `player`, darf u. a. `/ban`, `/kick`, `/pardon`, `/tp`, `/gamemode`)
  - `owner` (erbt von `admin`, Vollzugriff + Rang-Verwaltung)
- **Automatischer OP-Sync**: Server-OPs erhalten automatisch den Rang `owner`. Nach `/deop` fällt der Spieler auf seinen gespeicherten Rang (bzw. `player`) zurück.
- **Rang-Schutz**: Niedrigere Ränge (z. B. `admin`) können keine Spieler mit gleichem oder höherem Rang (z. B. `owner` oder andere `admin`s) bannen oder kicken – auch nicht offline oder über Selektoren wie `@a`.
- **Frei erweiterbar**: Beliebig viele neue Ränge in `config.yml` mit Berechtigungs-Vererbung (`inherits`), negierten Permissions (`-permission`) und Live-Reload (`/rank reload`).
- **UUID-Speicherung**: Zuweisungen werden in `plugins/Ranks/players.yml` gespeichert und funktionieren auch für Offline-Spieler sowie nach Namensänderungen.

## Befehle

Alias: `/ranks`

| Befehl | Beschreibung | Standard-Permission |
| --- | --- | --- |
| `/rank` oder `/rank info [Spieler]` | Zeigt den eigenen oder den Rang eines anderen Spielers an | `ranks.info` (`player`+) |
| `/rank list` | Listet alle konfigurierten Ränge nach Priorität auf | `ranks.list` (`player`+) |
| `/rank set <Spieler> <Rang>` | Weist einem Online- oder Offline-Spieler einen Rang zu | `ranks.set` (`owner` / Konsole) |
| `/rank reset <Spieler>` | Setzt einen manuell zugewiesenen Rang zurück | `ranks.reset` (`owner` / Konsole) |
| `/rank reload` | Lädt `config.yml` & `players.yml` ohne Server-Neustart neu | `ranks.reload` (`owner` / Konsole) |

## Installation

1. Baue das Plugin (oder nimm die fertige JAR `build/libs/ranks-1.0.0.jar`).
2. Kopiere die `.jar`-Datei in den `plugins/`-Ordner deines **Paper 26.2**-Servers.
3. Starte den Server – dabei wird `plugins/Ranks/config.yml` automatisch erstellt.

## Neuen Rang hinzufügen (Beispiel `moderator`)

Öffne `plugins/Ranks/config.yml` und ergänze unter `ranks:`:

```yaml
  moderator:
    display-name: "Mod"
    prefix: "<aqua><bold>[Mod]</bold> <aqua>"
    name-color: "aqua"
    weight: 30
    inherits:
      - player
    permissions:
      - "minecraft.command.kick"
      - "bukkit.command.kick"
```

Danach im Spiel oder in der Konsole `/rank reload` ausführen – der neue Rang ist sofort per `/rank set <Spieler> moderator` nutzbar und sortiert sich automatisch zwischen `admin` (50) und `player` (10) ein.

## Selbst bauen

Voraussetzung: **Java 25+** und **Gradle**.

```bash
gradle build
```

Die fertige Plugin-Datei liegt danach unter `build/libs/ranks-1.0.0.jar`.

---
description: Die Seite Arten - die Dokumentarten, aus denen die Ablage wählt, ihre Erläuterungen, Namen, Symbole und Titelmuster, und eine Art löschen.
order: 22
---

# Arten

Jedes Dokument kann eine Art haben, etwa Rechnung, Vertrag oder Bescheid. Auf dieser Seite bestimmen Sie, welche Arten es gibt. Die Liste
gilt für alle [Bereiche](doc:areas). Alle sehen die Arten, nur Administratoren ändern sie.

Eine neue Installation bringt eine Liste gängiger Arten mit. Ändern Sie sie, wie Sie möchten.

## Eine Art anlegen

1. Drücken Sie *Neue Art* und geben Sie einen Namen ein, auf Deutsch, auf Englisch oder in beiden Sprachen. Alle sehen den Namen in
   ihrer Sprache; fehlt er dort, sehen sie den anderen.
2. Wählen Sie ein *Symbol*. Es steht für die Art und für ihre Dokumente. Ohne Symbol zeigen sie ein leeres Blatt.
3. Geben Sie eine *Erläuterung* ein: was zu dieser Art gehört.
4. Sollen die Dokumente dieser Art gleich heißen, geben Sie ein [*Titelmuster*](#das-titelmuster) ein.
5. Drücken Sie *Anlegen*.

Zwei Arten dürfen nicht gleich heißen, auch nicht in verschiedenen Sprachen.

## Die Erläuterung entscheidet

Wird ein Dokument [abgelegt](doc:filing#was-von-selbst-geschieht), wählt das Sprachmodell seine Art nach den Namen und den Erläuterungen.
Passt keine, hat das Dokument keine Art; das Sprachmodell legt nie eine an.

- Nennen Sie, was zu der Art gehört: *Bestätigt eine Zahlung, einen Kauf oder eine Lieferung: Kassenbon, Quittung, Lieferschein,
  Spendenquittung.*
- Liegen zwei Arten nah beieinander, sagen Sie auch, was **nicht** dazugehört: *Nicht der Versicherungsschein.*

Eine Änderung gilt für die Dokumente, die von da an gelesen werden. Ein Dokument, das schon da ist, behält seine Art, bis Sie sie ändern
oder *Erneut lesen* wählen.

## Das Titelmuster

Mit einem *Titelmuster* bildet die Anwendung die [Titel](doc:filing#der-titel) der Dokumente dieser Art. Aus `{kind} {subject} {period} –
{correspondent}` wird `Rechnung Webhosting 08/2026 – Beispiel Hosting GmbH`.

| Platzhalter | Wofür er steht |
|---|---|
| `{kind}` | der Name der Art |
| `{subject}` | der Gegenstand des Dokuments |
| `{period}` | der Zeitraum, für den es gilt |
| `{correspondent}` | der Name des Korrespondenten |

- Was ein Dokument nicht hat, entfällt mit dem Trennzeichen davor: `Rechnung Waschmaschine – Beispiel GmbH`.
- Fragt das Muster nach dem Gegenstand und hat ein Dokument keinen, gibt das Sprachmodell den Titel, so wie ohne Muster.
- Alles andere im Muster wird übernommen, wie es dasteht.
- Eine Änderung gilt sofort, für alle Dokumente dieser Art. Ein Titel, den jemand geschrieben hat, bleibt.

## Eine Art löschen

Drücken Sie *Löschen*. Sie werden vorher gefragt und sehen, wie viele Dokumente diese Art haben. Sie bleiben, ohne Art. Eine
gelöschte Art lässt sich nicht wiederherstellen.

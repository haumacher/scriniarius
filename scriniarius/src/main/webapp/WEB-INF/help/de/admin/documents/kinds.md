---
description: Die Seite Arten - die Dokumentarten, aus denen die Ablage wählt, ihre Erläuterungen, Namen, Symbole, Werte und Titelmuster, und eine Art löschen.
order: 10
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
5. Nennen Sie unter *Werte*, [was aus den Dokumenten dieser Art übernommen werden soll](#die-werte).
6. Drücken Sie *Anlegen*.

Zwei Arten dürfen nicht gleich heißen, auch nicht in verschiedenen Sprachen.

## Die Erläuterung entscheidet

Wird ein Dokument [abgelegt](doc:filing#was-von-selbst-geschieht), wählt das Sprachmodell seine Art nach den Namen und den Erläuterungen.
Passt keine, hat das Dokument keine Art; das Sprachmodell legt nie eine an.

- Nennen Sie, was zu der Art gehört: *Bestätigt eine Zahlung, einen Kauf oder eine Lieferung: Kassenbon, Quittung, Lieferschein,
  Spendenquittung.*
- Liegen zwei Arten nah beieinander, sagen Sie auch, was **nicht** dazugehört: *Nicht der Versicherungsschein.*

Eine Änderung gilt für die Dokumente, die von da an gelesen werden. Ein Dokument, das schon da ist, behält seine Art, bis Sie sie ändern
oder *Erneut lesen* wählen.

## Die Werte

Manche Arten nennen mehr als ein Datum und einen Betrag: eine Standmitteilung den Rückkaufswert, eine Gehaltsabrechnung das Netto. Unter
*Werte* bestimmen Sie, was aus den Dokumenten einer Art übernommen wird. Es steht [im Dokument](doc:documents#die-werte-eines-dokuments)
unter den Terminen.

Drücken Sie *Bearbeiten* und fügen Sie für jeden Wert eine Zeile hinzu:

| Spalte | Was Sie eingeben |
|---|---|
| *Name* | Wie der Wert heißt, auf Deutsch, auf Englisch oder in beiden Sprachen. Die Werte einer Art brauchen verschiedene Namen, in allen Sprachen. |
| *Typ* | *Geldbetrag*, *Zahl mit Einheit*, *Prozentsatz*, *Datum* oder *Text*. |
| *Erläuterung* | Was der Wert ist und worin er sich von anderen unterscheidet, die das Dokument nennt: *Der garantierte Betrag bei einer Kündigung zum Stichtag.* |

- **Nur was das Dokument nennt,** wird übernommen. Ein Wert, den es nicht nennt, fehlt dort, ebenso eine Zahl, die nicht in seinem Text steht.
- **Die Reihenfolge** der Zeilen gilt auch in den Dokumenten.
- **Ein neuer Wert** gilt für die Dokumente, die von da an gelesen werden. Damit ihn auch die vorhandenen bekommen, wählen Sie sie aus und
  dann [*Erneut lesen*](doc:filing#erneut-lesen).
- **Benennen Sie einen Wert um,** ändert sich sein Name in allen Dokumenten.
- **Ändern Sie den Typ,** zeigen die Dokumente, was sie haben, bis sie erneut gelesen werden oder jemand es berichtigt.
- **Löschen Sie einen Wert,** verlieren ihn auch die Dokumente. Beim Speichern werden Sie gefragt und sehen, wie viele das sind.
- **Was zu zahlen ist oder gezahlt wurde,** braucht keinen Wert: Es ist der *Betrag* des Dokuments. Ein Guthaben oder eine
  Versicherungssumme ist keiner.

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

Drücken Sie *Löschen*. Sie werden vorher gefragt und sehen, wie viele Dokumente diese Art haben. Sie bleiben, ohne Art,
verlieren aber die [Werte](#die-werte), die sie von ihr haben. Eine gelöschte Art lässt sich nicht wiederherstellen.

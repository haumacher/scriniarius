---
description: Akten und Dokumente als Ordner und Dateien auf Ihrem Rechner - den Dateimanager verbinden, was Hinzufügen, Verschieben, Umbenennen und Löschen bewirken, und wie die Dateien heißen.
order: 120
---

# Dateimanager

Der Dateimanager Ihres Rechners kann Ihre Akten als Ordner und Ihre Dokumente als Dateien zeigen. Sie können sie dort öffnen und,
wenn Sie möchten, auch ordnen.

## Verbinden

1. Wählen Sie auf der Seite *Akten* im Menü *Mehr* über den Akten den Befehl *Im Dateimanager öffnen*.
2. Drücken Sie *Token zum Lesen*, wenn Sie nur nachsehen möchten, oder *Token zum Ändern*, wenn Sie auch Dateien hinzufügen und
   verschieben möchten. Ein Token ist ein Passwort nur für diesen Zweck. Es wird **nur einmal** angezeigt, lassen Sie den Dialog also
   noch offen.
3. Verbinden Sie Ihren Rechner mit der angezeigten Adresse:
   - **Windows:** im Explorer „Netzlaufwerk verbinden“
   - **macOS:** im Finder „Mit Server verbinden“
   - **Linux:** im Dateimanager „Andere Orte“, mit der zweiten Adresse
   - **Android (RSAF):** Beenden Sie die App nach jeder Änderung an der Verbindung mit „Stopp erzwingen“, sonst gilt die alte weiter.
4. Melden Sie sich mit dem angezeigten Anmeldenamen und dem Token als Passwort an.

Sie sehen die Ordner *Akten* und *Eingang*. Haben Sie auf mehrere [Bereiche](doc:areas) Zugriff, sehen Sie einen Ordner für jeden Bereich
und darin diese beiden Ordner.

## Was geschieht, wenn Sie etwas ändern

Dazu brauchen Sie ein Token zum Ändern.

| Was Sie tun | Was geschieht |
|---|---|
| Eine [Datei](doc:adding#hochladen), etwa eine PDF-Datei, ein Bild oder eine Word-Datei, in *Eingang* legen | Sie wird gelesen und [abgelegt](doc:filing). Danach verschwindet sie aus dem Ordner und liegt in ihrer Akte. |
| Eine Datei in eine Akte legen | Sie wird ein Dokument dieser Akte. Sie wird gelesen, bleibt aber, wo Sie sie hingelegt haben. |
| Eine [Datei, die sich nicht lesen lässt](doc:adding#andere-dateien), hineinlegen | Sie bleibt unverändert, wo Sie sie hingelegt haben, auch in *Eingang*. |
| Ein Dokument in eine andere Akte verschieben | Es wechselt die Akte. |
| Ein Dokument in *Eingang* verschieben | Es verlässt seine Akten und wird neu abgelegt. |
| Ein Dokument in eine Akte kopieren | Es liegt danach in beiden Akten. Es bleibt ein Dokument, es werden nicht zwei. Innerhalb derselben Akte geht das nicht, denn das Archiv hat jedes Dokument nur einmal. |
| Ein Dokument umbenennen | Sein Titel ändert sich, und [sein Datum](#umbenennen), wenn der neue Name mit einem anderen beginnt. |
| Einen Ordner anlegen oder umbenennen | Sie legen eine Akte an oder benennen sie um. |
| Ein Dokument löschen | Liegt es noch in anderen Akten, verlässt es nur diese. In seiner letzten Akte oder in *Eingang* wird es gelöscht. In der Anwendung können Sie es [wiederherstellen](doc:documents#wiederherstellen). |
| Einen Ordner löschen | Das geht nur bei einer leeren Akte. |

Von einer Word-Datei, anderen [Office- und Textdateien](doc:adding#office--und-textdateien) und einer [XRechnung](doc:adding#elektronische-rechnungen) sehen Sie die PDF-Datei, die daraus
gemacht wurde. Bis es sie gibt, und wenn sich keine machen ließ, sehen Sie das Original. Speichern Sie eine solche Datei erneut unter
ihrem alten Namen, ersetzt die neue Datei das Original, und das Dokument wird neu gelesen. Eine PDF-Datei an ihrer Stelle entfernt
das Original.

In einen anderen Bereich lässt sich hier nichts verschieben. Nehmen Sie dafür *In anderen Bereich verschieben* am
[Dokument](doc:areas#ein-dokument-verschieben).

## Wie die Dateien heißen

Zunächst heißt eine Datei so: `2026-11-27 Stromrechnung.pdf`. Mit dem Datum vorn steht ein Ordner in zeitlicher Reihenfolge. Um das zu
ändern, wählen Sie *Dateinamen* im Menü *Mehr* über den Akten. Im *Muster* werden die Wörter in geschweiften Klammern ersetzt:

| Platzhalter | Wird zu |
|---|---|
| `{date}` | Datum des Dokuments |
| `{title}` | Titel |
| `{correspondent}` | Absender |
| `{kind}` | Art, etwa „Rechnung“ |

Was ein Dokument nicht hat, entfällt: Ohne Datum heißt die Datei `Stromrechnung.pdf`. Eine neue Datei hat ein Datum, wenn [ihr Name damit
beginnt](doc:adding#ein-datum-im-dateinamen), sonst erst, wenn sie gelesen ist. Speichern Sie eine Datei unter einem Namen, der schon im Ordner steht, ersetzt sie die vorhandene.

*Beispiel* zeigt sofort, was herauskommt. Das Muster gilt nur für Sie; andere Benutzer behalten ihres. Auch eine Datei, die Sie
beim [Dokument](doc:documents) mit *Herunterladen* holen, heißt so.

### Umbenennen

Beginnt Ihr Muster mit `{date}`, wie anfangs, gehört das Datum vorn im Namen zum Dokument: Benennen Sie `2026-12-24 Lageplan.dwg` in
`2026-12-25 Lageplan.dwg` um, ändert sich das Datum, und der Titel bleibt. Lassen Sie das Datum weg, ändert sich nur der Titel. Bei jedem
anderen Muster ändert Umbenennen nur den Titel.

## Die Verbindung beenden

Öffnen Sie oben rechts das Menü mit Ihrem Namen, dann *Einstellungen* und dort *Verbundene Anwendungen*. Wählen Sie den Eintrag
*Dateimanager* und drücken Sie *Widerrufen*.

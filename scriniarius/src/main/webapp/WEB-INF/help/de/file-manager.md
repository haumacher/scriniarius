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
| Ein Dokument umbenennen | Sein Titel ändert sich, und [sein Datum](#umbenennen), wenn der neue Name mit einem anderen beginnt. Ein Name mit anderer Endung, etwa `.bak` statt `.pdf`, [ändert nichts](#temporäre-dateien-und-sicherungskopien). |
| Einen Ordner anlegen oder umbenennen | Sie legen eine Akte an oder benennen sie um. |
| Ein Dokument löschen | Liegt es noch in anderen Akten, verlässt es nur diese. In seiner letzten Akte oder in *Eingang* wird es gelöscht. In der Anwendung können Sie es 90 Tage lang [wiederherstellen](doc:documents#wiederherstellen), danach ist es endgültig gelöscht. Ein [Auszug](doc:statements#einen-auszug-löschen), dessen Zahlungen gebucht sind, lässt sich nur in der Anwendung löschen. |
| Einen Ordner löschen | Das geht nur bei einer leeren Akte. |

Von einer Word-Datei, anderen [Office- und Textdateien](doc:adding#office--und-textdateien) und einer [XRechnung](doc:adding#elektronische-rechnungen) sehen Sie die PDF-Datei, die daraus
gemacht wurde. Bis es sie gibt, und wenn sich keine machen ließ, sehen Sie das Original. Speichern Sie eine solche Datei erneut unter
ihrem alten Namen, ersetzt die neue Datei das Original, und das Dokument wird neu gelesen. Eine PDF-Datei an ihrer Stelle entfernt
das Original.

Am frühen Sonntagmorgen um drei Uhr ist die Anwendung ein paar Minuten nicht erreichbar. Bekommen Sie dann einen Fehler, versuchen
Sie es etwas später noch einmal. Ihr Administrator kann eine andere Zeit gewählt haben.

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
| `{kind}` | [Art](doc:filing#was-von-selbst-geschieht), etwa „Rechnung“, in Ihrer Sprache |

Was ein Dokument nicht hat, entfällt: Ohne Datum heißt die Datei `Stromrechnung.pdf`. Eine neue Datei hat ein Datum, wenn [ihr Name damit
beginnt](doc:adding#ein-datum-im-dateinamen), sonst erst, wenn sie gelesen ist.

*Beispiel* zeigt sofort, was herauskommt. Das Muster gilt nur für Sie; andere Benutzer behalten ihres. Auch eine Datei, die Sie
beim [Dokument](doc:documents) mit *Herunterladen* holen, heißt so.

Speichern Sie eine Datei unter einem Namen, der schon im Ordner steht, kommt es auf den Ordner an:

- In einer Akte ersetzt sie die vorhandene. So können Sie eine Datei öffnen, ändern und speichern.
- In *Eingang* wird nie etwas ersetzt. Die neue Datei wird ein eigenes Dokument, und die ältere heißt dort nun zum Beispiel
  `Abrechnung (2).pdf`. Hat der Bereich genau diese Datei schon, geschieht nichts. Bearbeiten Sie eine Datei deshalb erst, wenn sie in einer
  Akte liegt: In *Eingang* gibt es nach jedem Speichern ein Dokument mehr.

### Umbenennen

Beginnt Ihr Muster mit `{date}`, wie anfangs, gehört das Datum vorn im Namen zum Dokument: Benennen Sie `2026-12-24 Lageplan.dwg` in
`2026-12-25 Lageplan.dwg` um, ändert sich das Datum, und der Titel bleibt. Lassen Sie das Datum weg, ändert sich nur der Titel. Bei jedem
anderen Muster ändert Umbenennen nur den Titel.

## Mit mehreren Geräten an einer Datei arbeiten

Eine Passwortdatenbank, eine Tabelle oder jede andere Datei, die Sie immer wieder ändern, kann einmal im Archiv liegen,
und die Programme auf allen Ihren Geräten öffnen und speichern sie dort.

1. Legen Sie die Datei in eine Akte.
2. Öffnen Sie sie im Programm über ihre WebDAV-Adresse: die Adresse aus *Im Dateimanager öffnen*, gefolgt von den
   Ordnern und dem Namen der Datei. Ein Programm, das solche Adressen nicht kennt, öffnet sie im verbundenen Ordner.
3. Nehmen Sie für jedes Gerät ein eigenes *Token zum Ändern*. Geht ein Gerät verloren, widerrufen Sie nur dieses.

Ändern zwei Geräte die Datei gleichzeitig, erfährt ein Programm, das vor dem Speichern nach Änderungen sieht, dass die
Datei inzwischen geändert wurde, und nichts wird überschrieben. Meist bietet es dann an, die neue Fassung zu öffnen oder
beide zusammenzuführen. Ein Schlagwort oder eine Notiz, die Sie in der Anwendung eintragen, zählt nicht als solche
Änderung. Ein Programm, das die Datei während der Arbeit sperrt, hält die anderen vom Speichern ab; lesen können sie
weiterhin. Ist das Gerät nicht mehr da, endet seine Sperre nach zehn Minuten. In der Anwendung gilt eine Sperre nicht:
Dort lässt sich das Dokument weiterhin ändern.

Ein Programm, das weder nachsieht noch sperrt, kann überschreiben, was ein anderes Gerät gespeichert hat. Sind Sie nicht
sicher, schließen Sie die Datei auf dem einen Gerät, bevor Sie sie auf dem anderen ändern.

### Temporäre Dateien und Sicherungskopien

Viele Programme speichern in mehreren Schritten, mit einer temporären Datei oder einer Sicherungskopie neben der Datei.
Das Dokument übersteht das: Es bekommt den neuen Inhalt und behält Titel, Akten, Schlagwörter und Notizen. Davon merken
Sie unter Umständen etwas:

- Eine Datei, deren Name auf `.tmp` endet oder mit `~` oder einem Punkt beginnt, **bleibt nicht**. Nur Sie sehen sie,
  und sie verschwindet eine Stunde nach der letzten Verwendung. Ein Dokument wird sie, sobald Sie ihr einen anderen
  Namen geben.
- Geben Sie einem Dokument einen Namen mit anderer Endung, etwa `Passwörter.bak` statt `Passwörter.kdbx`, ist das eine
  Sicherungskopie: Nur Sie sehen sie, eine Stunde lang. Das Dokument selbst bleibt unverändert. In Ihrem Ordner fehlt
  es, bis Sie eine Datei unter seinem alten Namen speichern oder der Sicherungskopie diesen Namen wieder geben;
  spätestens nach einer Stunde ist es wieder da.
- Löschen Sie ein Dokument, während eine solche Datei von Ihnen im selben Ordner liegt, verschwindet es sofort aus Ihrem
  Ordner, wird aber erst nach einer Minute gelöscht. Ändert es jemand in dieser Minute, bleibt es.

Für solche Dateien hat jeder Benutzer 500 MB Platz.

## Die Verbindung beenden

Öffnen Sie oben rechts das Menü mit Ihrem Namen, dann *Einstellungen* und dort *Verbundene Anwendungen*. Wählen Sie den Eintrag
*Dateimanager* und drücken Sie *Widerrufen*.

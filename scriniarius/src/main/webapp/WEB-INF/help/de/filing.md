---
description: Die Seite Eingang und was mit einem neuen Dokument von selbst geschieht, vermutete Duplikate, eine fehlgeschlagene Ablage und erneutes Ablegen.
order: 20
---

# Ablage

Die Seite *Eingang* zeigt die Dokumente, die in keiner Akte liegen. Wie viele es sind, sagt die Zahl neben *Eingang* in der
Navigation. Im besten Fall ist er leer: Ein Dokument bleibt nur hier, bis es abgelegt ist.

## Was von selbst geschieht

Ein Sprachmodell liest jedes neue Dokument. Dem, was darin steht, entnimmt es

- den Titel, das Datum, die Art und eine kurze Zusammenfassung,
- den Betrag, die Referenznummer und die [Termine](doc:dates), etwa wann eine Zahlung fällig ist,
- den [Korrespondenten](doc:correspondents), also von wem es kommt, die Personen, die es betrifft, und
  [Schlagwörter](doc:tags),
- die [Akten](doc:dossiers), in die es gehört.

Gibt es noch keinen passenden Korrespondenten, kein Schlagwort oder keine Akte, wird das Fehlende angelegt. Wie weit das Dokument
ist, sagt die Spalte *Ablage*:

| Ablage | Was es bedeutet |
|---|---|
| *Ausstehend* | Das Dokument wird gelesen oder wartet darauf. |
| *Abgelegt* | Das Dokument ist gelesen. Liegt es noch im Eingang, hat sich keine Akte gefunden, oder seine Akte wurde gelöscht. |
| *Vermutetes Duplikat* | Das Dokument sieht aus wie eines, das Sie schon haben. Sie entscheiden. |
| *Fehlgeschlagen* | Das Dokument konnte nicht gelesen werden. |

Ein Sprachmodell kann sich irren. Sehen Sie nach, was wichtig ist, vor allem Beträge und Termine, und berichtigen Sie es mit
*Bearbeiten*.

## Es hat sich keine Akte gefunden

Wählen Sie das Dokument aus, drücken Sie *Bearbeiten*, wählen Sie eine oder mehrere *Akten* und drücken Sie *Speichern*. Das
Dokument verlässt den Eingang.

## Ein Datum war nicht lesbar

Dann steht am Dokument *Diese Datumsangaben waren nicht lesbar. Bitte tragen Sie sie selbst ein.*, und darunter, welche es sind.
Tragen Sie sie mit *Bearbeiten* ein und schließen Sie danach die Meldung.

## Vermutete Duplikate

Ein Dokument sieht wie ein Duplikat aus, wenn ein früheres denselben Korrespondenten und dieselbe Referenznummer hat. Hat es keine
Referenznummer, zählen derselbe Korrespondent, dasselbe Datum und derselbe Betrag. Es wartet dann im Eingang. *Original öffnen*
zeigt das frühere Dokument.

- **Es ist noch einmal dasselbe Papier:** Löschen Sie das neue mit *Dokument löschen* im Menü *Mehr*. Achten Sie darauf, dass Sie
  nicht gerade das Original geöffnet haben.
- **Es ist ein anderes,** etwa eine Mahnung mit der Nummer der Rechnung: Drücken Sie *Kein Duplikat*. Das Dokument wird
  abgelegt und gilt nie wieder als Duplikat.

Ein Dokument, das Sie selbst in eine Akte gelegt haben, bleibt dort, auch wenn es ein Duplikat ist.

## Die Ablage ist fehlgeschlagen

Das Dokument und seine Datei sind da, nur die Beschreibung fehlt. Der Grund steht über dem Dokument. Wählen Sie im Menü
*Mehr* den Befehl *Erneut ablegen*, damit es noch einmal gelesen wird. Schlägt auch das fehl, tragen Sie Titel, Akte und
Termine mit *Bearbeiten* selbst ein. Geschieht es bei jedem Dokument, sagen Sie Ihrem Administrator Bescheid.

## Erneut ablegen

Mit *Erneut ablegen* im Menü *Mehr* eines Dokuments wird es ganz neu gelesen, zum Beispiel wenn Sie inzwischen eine Akte
angelegt haben, in die es passt.

- Titel, Datum, Art, Korrespondent, Zusammenfassung, Betrag und Termine werden neu eingetragen, **auch dort, wo Sie sie
  berichtigt haben**. *Notizen* und *Papieroriginal* bleiben.
- Akten, die die Ablage ausgesucht hat, sucht sie neu aus. Haben Sie das Dokument selbst in eine Akte gelegt, bleibt es dort
  und bekommt keine andere.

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
  [Schlagwörter](doc:tags).

Gibt es noch keinen passenden Korrespondenten oder kein passendes Schlagwort, wird das Fehlende angelegt. Danach kommt das Dokument
in jede [Akte](doc:dossiers) mit einem passenden [Kennzeichen](doc:dossiers#kennzeichen), etwa der Nummer eines Zählers oder eines
Vertrags. Akten entstehen nie von selbst. Wie weit das Dokument ist, sagt die Spalte *Ablage*:

| Ablage | Was es bedeutet |
|---|---|
| *Ausstehend* | Das Dokument wird gelesen oder wartet darauf. |
| *Abgelegt* | Das Dokument ist gelesen und liegt in einer Akte. |
| *Keine Akte gefunden* | Das Dokument ist gelesen, aber keine Akte hat ein passendes Kennzeichen. |
| *Vermutetes Duplikat* | Das Dokument sieht aus wie eines, das Sie schon haben. Sie entscheiden. |
| *Fehlgeschlagen* | Das Dokument konnte nicht gelesen werden. |

Ein Sprachmodell kann sich irren. Sehen Sie nach, was wichtig ist, vor allem Beträge und Termine, und berichtigen Sie es mit
*Bearbeiten*.

## Es hat sich keine Akte gefunden

Kommen noch mehr Dokumente dieser Art, legen Sie eine Akte dafür an: Wählen Sie das Dokument aus und drücken Sie *Neue Akte*.

1. Geben Sie einen *Namen* ein. Mit *Teil von* wählen Sie die Akte, zu der die neue gehört.
2. Die Tabelle zeigt die Nummern, die das Dokument nennt, etwa eine Kundennummer oder eine Vertragsnummer, und seinen
   Korrespondenten. *Dokumente* sagt, auf wie vielen Dokumenten sie stehen. Setzen Sie den Haken bei allem, woran die Akte ihre
   Dokumente erkennen soll; eines davon genügt dann. Eine Rechnungsnummer steht nur auf diesem einen, eine Kundennummer
   vielleicht auf zu vielen.
3. Schreiben auch andere diese Nummer, zum Beispiel Ihre Bank, setzen Sie den Haken bei *Nur vom selben Korrespondenten*.
4. Drücken Sie *Anlegen*. Alle passenden Dokumente des Eingangs kommen in die Akte, und jedes spätere auch.

## Einer vorhandenen Akte zuordnen

Gibt es die Akte schon, drücken Sie am Dokument *Akte zuordnen* und wählen die Akte. Oder ziehen Sie das Dokument auf der Seite
[*Akten*](doc:dossiers#dokumente-ziehen) auf die Akte.

- **Damit die Akte solche Dokumente künftig selbst erkennt,** setzen Sie den Haken bei einer oder mehreren Nummern oder beim
  Korrespondenten. Sie werden zu [Kennzeichen](doc:dossiers#kennzeichen) der Akte, und passende Dokumente des Eingangs kommen gleich
  mit. Ohne Haken wird nur dieses eine Dokument zugeordnet; auf die Nummern müssen Sie dann nicht warten.
- **Liegt das Dokument schon in einer Akte,** bleibt es auch dort. Soll es umziehen, setzen Sie den Haken bei *Dort herausnehmen*.

Ein Dokument, das Sie selbst zugeordnet haben, bleibt in allen seinen Akten, auch wenn Sie später *Erneut ablegen* wählen.

## Ein Datum war nicht lesbar

Dann steht am Dokument *Diese Datumsangaben waren nicht lesbar. Bitte tragen Sie sie selbst ein.*, und darunter, welche es sind.
Tragen Sie sie mit *Bearbeiten* ein und schließen Sie danach die Meldung.

## Vermutete Duplikate

Ein Dokument sieht wie ein Duplikat aus, wenn ein früheres in derselben Akte dasselbe Datum und denselben Betrag hat. Ohne Datum oder
ohne Betrag gilt es nie als eines. Es wartet dann im Eingang. *Original öffnen*
zeigt das frühere Dokument.

- **Es ist noch einmal dasselbe Papier:** Löschen Sie das neue mit *Dokument löschen* im Menü *Mehr*. Achten Sie darauf, dass Sie
  nicht gerade das Original geöffnet haben.
- **Es ist ein anderes,** etwa zwei Rechnungen vom selben Tag über denselben Betrag: Drücken Sie *Kein Duplikat*. Das Dokument wird
  abgelegt und gilt nie wieder als Duplikat.

Ein Dokument, das Sie selbst in eine Akte gelegt haben, bleibt dort, auch wenn es ein Duplikat ist.

## Die Ablage ist fehlgeschlagen

Das Dokument und seine Datei sind da, nur die Beschreibung fehlt. Der Grund steht über dem Dokument. Wählen Sie im Menü
*Mehr* den Befehl *Erneut lesen*, damit es noch einmal gelesen wird. Schlägt auch das fehl, tragen Sie Titel, Akte und
Termine mit *Bearbeiten* selbst ein. Geschieht es bei jedem Dokument, sagen Sie Ihrem Administrator Bescheid.

## Erneut ablegen

*Erneut ablegen* im Menü *Mehr* eines Dokuments vergleicht es noch einmal mit den Kennzeichen der Akten, zum Beispiel wenn Sie
diese geändert haben. *Alle erneut ablegen* im Menü *Mehr* über den Dokumenten tut das für alle angezeigten Dokumente. Gelesen
werden sie dabei nicht, und nichts, was Sie berichtigt haben, ändert sich.

Akten, die die Ablage ausgesucht hat, sucht sie neu aus: Ein Dokument, das zu keiner mehr passt, kommt in den Eingang. Haben Sie das
Dokument selbst in eine Akte gelegt, bleibt es dort und bekommt keine andere.

## Erneut lesen

Mit *Erneut lesen* im Menü *Mehr* eines Dokuments wird seine Datei ganz neu gelesen und das Dokument danach abgelegt. Titel, Datum,
Art, Korrespondent, Zusammenfassung, Betrag und Termine werden neu eingetragen, **auch dort, wo Sie sie berichtigt haben**.
*Notizen* und *Papieroriginal* bleiben.

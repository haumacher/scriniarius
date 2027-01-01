---
description: Die Seite Eingang und was mit einem neuen Dokument von selbst geschieht, wohin die gerade hinzugefügten Dokumente abgelegt wurden, vermutete Duplikate, eine fehlgeschlagene Ablage und erneutes Ablegen.
order: 20
---

# Ablage

Die Seite *Eingang* zeigt die Dokumente, die in keiner Akte liegen. Wie viele es sind, sagt die Zahl neben *Eingang* in der
Navigation. Im besten Fall ist er leer und sagt *Alles ist abgelegt.*: Ein Dokument bleibt nur hier, bis es abgelegt ist.

## Was von selbst geschieht

Ein Sprachmodell liest jedes neue Dokument. Dem, was darin steht, entnimmt es

- den [Titel](#der-titel), das Datum (nennt das Dokument nur den Monat, dessen ersten Tag), die Art und eine kurze Zusammenfassung,
- den *Gegenstand*, also worum es geht, in wenigen Worten, und den *Zeitraum*, für den es gilt,
- den Betrag, die [Nummern](doc:documents#die-nummern-eines-dokuments) und die [Termine](doc:dates), etwa wann eine Zahlung fällig ist,
- die [Werte](doc:documents#die-werte-eines-dokuments), die zu seiner Art gehören, etwa das Guthaben eines Auszugs,
- den [Korrespondenten](doc:correspondents), also von wem es kommt, den
  [Empfänger](doc:documents#der-empfänger-und-die-personen), die Personen, die es betrifft, und [Schlagwörter](doc:tags).

Der Betrag ist, was zu zahlen ist oder gezahlt wurde. Ein Guthaben, eine Versicherungssumme oder schon abgezogene Kosten sind keiner,
können aber unter den Werten stehen.

Die Art ist eine von denen, die die Administratoren [pflegen](doc:admin/documents/kinds), ausgewählt nach ihrer Erläuterung: eine
Rechnung, ein Vertrag, ein Bescheid. Passt keine, hat das Dokument keine Art. Sein Symbol ist das seiner Art.

Das Datum eines Dokuments ist der Tag, an dem es ausgestellt wurde. Nennt das Dokument ihn nicht, nimmt die Ablage ein anderes Datum aus
dem Text, das zeigt, in welche Zeit das Dokument gehört, etwa den Tag einer Veranstaltung oder den Beginn eines Zeitraums. Gibt es auch
das nicht, wird der Tag der Fälligkeit das Datum, zum Beispiel bei der Ankündigung einer Lastschrift. Der letzte Tag für eine Kündigung
und der Tag, an dem etwas abläuft, werden es nicht. Passt nichts, bleibt das Dokument ohne Datum.

Der Text einer PDF-Datei, die Text enthält, etwa einer Rechnung aus einer E-Mail, wird genau so übernommen, wie er in der Datei steht,
und nur ihn bekommt das Sprachmodell. Bilder zählen dann nicht, auch nicht eine Seite, die nur aus einem Bild besteht, etwa eine
Rückseite mit Kleingedrucktem. Der Text eines Scans oder eines Fotos ist das, was das Sprachmodell dort liest.

Gibt es noch keinen passenden Korrespondenten oder kein passendes Schlagwort, wird das Fehlende angelegt. Danach kommt das Dokument
in jede [Akte](doc:dossiers) mit einem passenden [Kennzeichen](doc:dossiers#kennzeichen), etwa der Nummer eines Zählers oder eines
Vertrags. Akten entstehen nie von selbst. Wie weit das Dokument ist, sagt die Spalte *Ablage*, auf dem Handy die rechte Seite
seines Eintrags im Eingang:

| Ablage | Was es bedeutet |
|---|---|
| *Ausstehend* | Das Dokument wartet darauf, gelesen zu werden. |
| *Wird gelesen* | Das Dokument wird gerade gelesen. |
| *Abgelegt* | Das Dokument liegt in einer Akte. |
| *Keine Akte gefunden* | Keine Akte hat ein passendes Kennzeichen. |
| *Vermutetes Duplikat* | Das Dokument sieht aus wie eines, das Sie schon haben. Sie entscheiden. |
| *Fehlgeschlagen* | Das Dokument konnte nicht gelesen werden. |

[Eine Datei, die sich nicht lesen lässt,](doc:adding#andere-dateien) wartet nie: In einer Akte ist sie *Abgelegt*, im Eingang steht *Keine Akte
gefunden*, bis Sie sie zuordnen.

Ein Sprachmodell kann sich irren. Sehen Sie nach, was wichtig ist, vor allem Beträge und Termine, und berichtigen Sie es mit
*Bearbeiten*.

[Auszüge einer Bank](doc:statements), die Scriniarius kennt, liest es ohne das Sprachmodell. Sie kommen von selbst in die Akte ihres Kontos
und haben keine Zusammenfassung. Der erste Auszug eines Kontos wartet hier auf *Neue Akte*.

### Der Titel

Die Dokumente einer Reihe heißen gleich, zum Beispiel `Rechnung Webhosting 08/2026 – Beispiel Hosting GmbH`. Wie, bestimmt das
[Titelmuster](doc:admin/documents/kinds#das-titelmuster) der Art: Es setzt den Titel aus Art, Gegenstand, Zeitraum und
Korrespondent zusammen. Hat die Art kein Muster, oder fehlt dem Dokument der Gegenstand, nach dem das Muster fragt, gibt das Sprachmodell den Titel.
Ein bekannter Auszug heißt nach seiner Zeit, etwa `Kontoauszug Januar 2031`.

- **Der Gegenstand** ist für alle Dokumente einer Reihe derselbe, etwa *Strom* oder für einen bestimmten Vertrag *Lebensversicherung 12345*. Das
  Sprachmodell sieht dafür die Gegenstände der früheren Dokumente des Korrespondenten. Bei einem Kauf ist es das, was Sie gekauft haben.
- **Der Titel folgt.** Berichtigen Sie Gegenstand, Zeitraum, Art oder Korrespondent oder ändert jemand das Muster, ändert sich auch der Titel.
- **Ihr eigener Titel bleibt.** Drücken Sie *Bearbeiten* und schreiben Sie ihn in das Feld *Titel*, oder benennen Sie die Datei im
  [Dateimanager](doc:file-manager) um. Um den anderen zurückzubekommen, leeren Sie das Feld: Es zeigt dann, wie das Dokument heißen wird.
- **Bis es gelesen ist,** hat ein Dokument den Titel, mit dem es hinzugefügt wurde, etwa den Namen seiner Datei.

### Werte einer elektronischen Rechnung

Eine [elektronische Rechnung](doc:adding#elektronische-rechnungen) enthält ihre Werte als Daten, sie müssen also nicht von den Seiten
abgelesen werden. Datum, Betrag, Währung, Fälligkeit, Zahlungsart, Skonto, Absender,
Empfänger, Rechnungsnummer und Kundennummer kommen von dort. Was die
Daten nicht nennen, und alles andere, etwa Titel, Zusammenfassung und Schlagwörter, kommt vom Sprachmodell.

- Das Feld *Elektronische Rechnung* am Dokument nennt die Werte, die aus den Daten stammen. Ein Wert, den Sie ändern, wird dort nicht
  mehr genannt. Der Empfänger wird dort nie genannt.
- Der Betrag ist der, der noch zu zahlen ist. Ist die Rechnung schon bezahlt, ist es der Gesamtbetrag mit Steuern.
- Der Betrag einer Gutschrift ist nicht negativ. Dass Sie Geld bekommen, sagt das Dokument, nicht der Betrag.
- Um die Werte einer Rechnung, die Sie früher hinzugefügt haben, aus ihren Daten zu übernehmen, wählen Sie
  [*Erneut lesen*](doc:filing#erneut-lesen).

## Was gerade gelesen wird

Gelesen wird immer nur ein Dokument, das am längsten wartende zuerst. Über dem *Eingang* steht, welches es ist und wie viele
warten. Steht dort nichts, ist alles gelesen. Sie brauchen Scriniarius dafür nicht offen zu lassen.

- *Anhalten* lässt kein weiteres Dokument beginnen, für alle Nutzer. Das laufende wird zu Ende gelesen. *Fortsetzen* macht mit
  den wartenden weiter.
- **Antwortet das Sprachmodell nicht,** steht das an derselben Stelle. Die Dokumente warten. Scriniarius versucht es von Zeit zu
  Zeit von selbst wieder, mit *Fortsetzen* versuchen Sie es sofort. Dauert es länger, sagen Sie Ihrem Administrator Bescheid.
  Bis dahin [finden Sie die Dokumente über ihren Text](doc:documents#was-von-einem-neuen-dokument-gefunden-wird).
- **Sind Sie Administrator,** steht dort auch der Grund. *Sprachmodell einrichten* führt zur Seite *Geheimnisse* der
  Administration, wo Sie den Schlüssel eintragen. Drücken Sie danach im Eingang *Fortsetzen*.

## Wo die neuen Dokumente sind

Ein abgelegtes Dokument verlässt den Eingang. Um zu sehen, wohin es gekommen ist, drücken Sie *Gerade hinzugefügt* über den Dokumenten.
Die Liste zeigt dann auch die heute oder gestern hinzugefügten Dokumente, die schon abgelegt sind, mit ihren Akten. Das zuletzt
hinzugefügte steht oben.

- Es ist gleich, wie ein Dokument hinzugefügt wurde und von wem.
- Was im Eingang wartet, bleibt in der Liste, wie alt es auch ist. Auch ein Dokument, das abgelegt wird, während Sie die Liste ansehen,
  bleibt darin.
- Die Zahl neben *Eingang* zählt weiterhin nur, was nicht abgelegt ist.
- Drücken Sie *Gerade hinzugefügt* noch einmal, um nur den Eingang zu sehen. Ihre Wahl bleibt gemerkt.

## Es hat sich keine Akte gefunden

Solange es in einem Bereich überhaupt keine Akte gibt, kann nichts von selbst abgelegt werden. Ein Hinweis über dem *Eingang* sagt es, bis
Sie die erste anlegen.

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
  mit. Ohne Haken wird nur dieses eine Dokument zugeordnet.
- **Liegt das Dokument schon in einer Akte,** bleibt es auch dort. Soll es umziehen, setzen Sie den Haken bei *Dort herausnehmen*.

Um mehrere Dokumente zuzuordnen, wählen Sie alle aus, siehe [Mehrere Dokumente auf einmal](doc:documents#mehrere-dokumente-auf-einmal).

Ein Dokument, das Sie selbst zugeordnet haben, bleibt in allen seinen Akten, auch wenn Sie später *Erneut ablegen* wählen.

## Ein Datum war nicht lesbar

Dann steht am Dokument *Diese Datumsangaben waren nicht lesbar. Bitte tragen Sie sie selbst ein.*, und darunter, welche es sind.
Tragen Sie sie mit *Bearbeiten* ein und schließen Sie danach die Meldung. Ist das Datum des Dokuments selbst darunter, kann bis dahin
der Tag der Fälligkeit an seiner Stelle stehen.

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
Termine mit *Bearbeiten* selbst ein. Die Suche [findet das Dokument über seinen Text](doc:documents#was-von-einem-neuen-dokument-gefunden-wird)
trotzdem, wenn er in der Datei steht oder sich erkennen lässt.

## Erneut ablegen

*Erneut ablegen* im Menü *Mehr* eines Dokuments vergleicht es noch einmal mit den Kennzeichen der Akten, zum Beispiel wenn Sie
diese geändert haben. *Alle erneut ablegen* im Menü *Mehr* über den Dokumenten tut das für alle Dokumente des
Eingangs oder der ausgewählten Akte, ohne die ihrer Unterakten. Gelesen werden sie dabei nicht, und nichts, was Sie berichtigt haben,
ändert sich. Im Eingang bleiben die abgelegten Dokumente, die *Gerade hinzugefügt* zeigt, davon ausgenommen.

Akten, die die Ablage ausgesucht hat, sucht sie neu aus: Ein Dokument, das zu keiner mehr passt, kommt in den Eingang. Haben Sie das
Dokument selbst in eine Akte gelegt, bleibt es dort und bekommt keine andere.

Das geht auch mit einer [Datei, die sich nicht lesen lässt](doc:adding#andere-dateien): Tragen Sie den Korrespondenten ein, und sie kommt in die
Akte, die nur nach diesem fragt.

## Erneut lesen

Mit *Erneut lesen* im Menü *Mehr* eines Dokuments wird seine Datei ganz neu gelesen und das Dokument danach abgelegt. Titel, Datum,
Art, Korrespondent, Gegenstand, Zeitraum, Empfänger, Zusammenfassung, Betrag, Termine und Werte werden neu eingetragen, **auch dort, wo Sie sie
berichtigt haben**.
Passt keine Art, hat das Dokument danach keine. Nur wenn sich kein Datum findet, bleibt das vorhandene. *Notizen* und *Papieroriginal* bleiben.

Zahlungen eines Dokuments einer Bank, die jemand gelöscht hat, werden mit *Erneut lesen* wieder gebucht. Nur so kommen sie zurück: Sie bleiben gelöscht, wenn Scriniarius das Dokument von selbst liest,
wenn Sie seine Datei ersetzen, noch einmal speichern oder Seiten hinzufügen. Teilen Sie das Dokument, gilt das für das mit den ersten Seiten. Die anderen sind neu und werden vollständig gebucht. Als die
gelöschte gilt eine Zahlung, solange im Dokument derselbe Betrag auf demselben Konto steht, oder dasselbe Wertpapier mit derselben Stückzahl und denselben Beträgen. In einer anderen Datei muss auch der
Tag derselbe sein: In einem besseren Scan bleibt sie gelöscht, und die gleiche Miete im Auszug des nächsten Monats wird gebucht. Ist die Datei dieselbe und wird jetzt anders gelesen, werden Zeilen, die neben
einer gelöschten Zahlung neu sind, nicht von selbst gebucht. Das Dokument ist dann ein [offener Punkt](doc:open-items#dokument-anders-gelesen).

Sie können auch [mehrere Dokumente](doc:documents#mehrere-dokumente-auf-einmal) auf einmal erneut lesen lassen, etwa damit ältere die Titel
ihrer Reihe bekommen.

Auch der Text wird neu übernommen. So bekommen Sie zu einer früher hinzugefügten PDF-Datei den genauen Text, wenn sie Text enthält.

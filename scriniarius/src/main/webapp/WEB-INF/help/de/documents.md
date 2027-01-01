---
description: Die Seite Suche - Dokumente nach ihrem Inhalt finden, ihre Angaben berichtigen, die Datei herunterladen, ihre Seiten bearbeiten, ein Dokument löschen und wiederherstellen, und dasselbe mit mehreren Dokumenten auf einmal tun.
order: 30
---

# Suche

Die Seite *Suche* findet Dokumente nach dem, was darin steht, nicht nur nach dem Titel. Gesucht wird in dem
[Bereich](doc:areas), in dem Sie gerade sind.

## Suchen

Tippen Sie ein paar Wörter ein, zum Beispiel `Heizöl 2025`. Die Treffer erscheinen beim Tippen, die besten zuerst.

- Ein Dokument muss nicht alle Wörter enthalten.
- Suchen Sie Wörter in genau dieser Reihenfolge, setzen Sie sie in gerade Anführungszeichen: `"Kündigung des Vertrags"`.
- Hat Ihr Administrator es eingerichtet, findet die Suche auch Dokumente, die dasselbe mit anderen Worten sagen.
- Es werden höchstens 200 Treffer angezeigt. Gibt es mehr, steht es darüber: Geben Sie dann ein weiteres Wort ein.
- Mit dem Filter im Kopf einer Spalte grenzen Sie die Treffer ein, etwa auf Rechnungen. Auf dem Handy sind die Treffer eine
  Liste ohne Spalten; mit dem Feld *Suche* darüber grenzen Sie sie auf die mit einem Wort im Titel, im Korrespondenten oder im
  Datum ein.

Ein Dokument, das Sie gerade erst hinzugefügt oder geändert haben, wird nach ein paar Sekunden gefunden.

### Was von einem neuen Dokument gefunden wird

- **Eine PDF-Datei mit Text,** etwa eine Rechnung aus einer E-Mail, wird sofort über jedes Wort darin gefunden, auch bevor sie
  gelesen ist und auch wenn kein Sprachmodell antwortet.
- **Ein Scan oder ein Foto** ist ein Bild. Es wird über seinen Text gefunden, sobald das Sprachmodell es gelesen hat. Antwortet dieses
  nicht oder ist das Lesen des Dokuments fehlgeschlagen, erkennt Scriniarius den Text selbst, wenn Ihr Administrator es
  eingerichtet hat. Das dauert ein paar Sekunden je Seite und ist ungenauer: Ein Wort kann fehlen oder falsch geschrieben sein.

- **[Jede andere Datei](doc:adding#andere-dateien)** wird über ihren Titel gefunden und über das, was Sie eintragen, nicht über ihren
  Inhalt.

Bis das Dokument gelesen ist, dient dieser Text nur der Suche. Titel, Datum, Betrag und Akte kommen vom Sprachmodell oder von
Ihnen.

## Ein Dokument ansehen und berichtigen

Wählen Sie ein Dokument aus. Sie sehen, was über das Dokument bekannt ist, und die *Vorschau* seiner Datei. Das ist auf allen
Seiten mit Dokumenten gleich.

Um etwas zu ändern, drücken Sie *Bearbeiten* und danach *Speichern*. Unter *Weiteres* ist Platz für eigene *Notizen* und für den
Ort, an dem Sie das *Papieroriginal* aufbewahren.

Brauchen Sie die Datei auf Ihrem Rechner, etwa um sie per E-Mail zu verschicken, drücken Sie *Herunterladen*. Sie heißt dann wie
im [Dateimanager](doc:file-manager#wie-die-dateien-heißen).

Kann Scriniarius die Datei [nicht lesen](doc:adding#andere-dateien), gibt es keine Vorschau, nur *Herunterladen*. *Erneut lesen*, *Seiten
bearbeiten* und *Seite hinzufügen* gehen dann nicht.

Um die Datei zu ersetzen, drücken Sie *Bearbeiten* und wählen unter *Weiteres* im Feld *Datei* eine andere. Titel, Akten und alles, was Sie eingetragen
haben, bleiben. Lässt sich die neue Datei nicht lesen, entfallen die Zusammenfassung und der Text der alten. Ließ sich nur die alte nicht
lesen, wird die neue gelesen wie ein neues Dokument. Was aus der alten Datei gebucht ist, wird zurückgenommen. Nur wenn auch die neue ein Dokument einer Bank ist und eine Zahlung
verschwinden würde, zu der jemand etwas ergänzt hat, [fragt](doc:open-items#dokument-anders-gelesen) es vorher.

Ein [Auszug der Bank](doc:statements) zeigt oben die *Angaben der Bank*: welche Tage er umfasst, die Salden, das Konto und wie viele seiner Zeilen gebucht
sind. Ist er nicht gebucht, steht dort der Grund. Darunter sehen Sie, [was gelesen wurde](doc:statements#was-gelesen-wird): die Zeilen eines Auszugs oder
eine [Abrechnung](doc:portfolio#was-in-einer-abrechnung-steht) mit ihren Kosten.

## Vom Dokument zu Korrespondent, Schlagwörtern und Akten

In einem Dokument sind der Korrespondent, die Schlagwörter und die Akten Links. Klicken Sie darauf, sehen Sie den Korrespondenten mit
allen seinen Dokumenten, alle Dokumente mit dem Schlagwort oder die Akte. *Duplikat von* bringt Sie zu dem anderen Dokument, in seiner
Akte oder im Eingang. *Bezahlt durch* steht da, wenn das Dokument die [Rechnung zu einer Zahlung](doc:accounts#die-rechnung) ist, und führt zu
der Zahlung.

Auch in den Listen der Dokumente sind diese Namen Links. Um dort ein Dokument auszuwählen, klicken Sie daneben, zum Beispiel auf den
Titel.

Haben Sie etwas geändert und noch nicht gespeichert, werden Sie vorher gefragt. Mit *Abbrechen* kommen Sie zu Ihren Änderungen zurück.

## Die Originaldatei

Ist ein Dokument aus einer Office- oder Textdatei entstanden, etwa aus einer Word-Datei, oder aus einer elektronischen Rechnung in XML, zeigen die Vorschau und *Herunterladen* die
PDF-Datei, die daraus gemacht wurde. Die Datei, wie Sie sie hinzugefügt haben, bleibt unverändert erhalten: Wählen Sie
*Originaldatei herunterladen* im Menü *Mehr* des Dokuments.

Um sie zu ersetzen, drücken Sie *Bearbeiten* und wählen unter *Weiteres* im Feld *Originaldatei* eine andere Datei. Daraus wird eine
neue PDF-Datei gemacht, und das Dokument wird neu gelesen. *Seiten bearbeiten* ändert nur die PDF-Datei.

## Der Empfänger und die Personen

*Empfänger* ist der Name, an den das Dokument gerichtet ist, so wie er dort steht, zum Beispiel `Erika Beispiel` oder der Name einer Firma.
Bei einer Rechnung ist es der, auf den sie ausgestellt ist. Das Feld fehlt, wenn das Dokument niemanden nennt, etwa ein Kassenbon. Wurde
der Name falsch gelesen, berichtigen Sie ihn mit *Bearbeiten*.

*Personen* sind die Menschen, die das Dokument betrifft. Sie werden aus den Personen ausgewählt, die Ihr Administrator eingetragen hat.
Ist der Empfänger darunter, wählt die Ablage auch diese Person aus, selbst wenn das Dokument den Namen anders schreibt. Wer nicht
eingetragen ist, steht nur im Feld *Empfänger*, und es wird keine Person dafür angelegt.

Soll ein Empfänger auch unter den Personen stehen, bitten Sie Ihren Administrator, ihn als Person einzutragen: *Neue Person* auf der Seite
*Personen* der Administration, ohne *Login erlauben*, wenn er Scriniarius nicht benutzen soll. Wählen Sie danach für seine Dokumente
[*Erneut lesen*](doc:filing#erneut-lesen).

In den Listen der Dokumente können Sie den Empfänger als Spalte anzeigen: Wählen Sie ihn unter *Spalten* über der Liste aus.

## Die Nummern eines Dokuments

Unter *Nummern* stehen die Nummern, die der Absender im Dokument verwendet, mit ihrer Bezeichnung: die des Kunden, eines
Vertrags, eines Zählers, der Rechnung. Sie werden beim Einlesen erfasst. *Neue Akte* und *Akte zuordnen* bieten sie als
[Kennzeichen](doc:dossiers#kennzeichen) an, an denen eine Akte ihre Dokumente erkennt.

Fehlt eine Nummer oder wurde sie falsch gelesen, tragen Sie sie mit *Bearbeiten* ein. Die Ablage findet ein Dokument über die
Nummern dieser Liste ebenso wie über seinen Text.

## Angaben zur Zahlung

Bei einer Rechnung stehen beim Betrag auch *Rechnungsnummer* und *Zahlungsart*, wenn das Dokument sie nennt, und bei Skonto der Prozentsatz und der letzte Tag dafür.
*Rechnungssumme* ist die ganze Summe, wenn sie vom Betrag abweicht, etwa bei einer Jahresabrechnung vor Abzug der Abschläge. An der
*Rechnungsnummer*, bei einer angekündigten Abbuchung an der Mandats-ID und *Fällig*, findet die Rechnung [ihre Zahlung](doc:accounts#die-rechnung) in derselben Akte. Berichtigen Sie sie mit *Bearbeiten*, wird neu gesucht.

*Guthaben* sagt, dass der Betrag nicht zu zahlen ist, sondern zu Ihnen zurückkommt.

## Angaben zu einem Vertrag

Steht in einem Brief, was immer wieder zu zahlen ist, finden Sie es unter *Vertrag*: die *Vertragsnummer*, den *Regelmäßigen Betrag* und
den *Rhythmus*, ab wann das gilt, und das Ende des Vertrags. Wurde etwas falsch gelesen oder fehlt es, tragen Sie es mit *Bearbeiten* ein. Danach richtet
sich, ob Sie nach einem [neuen Vertrag](doc:open-items#neuer-vertrag) oder der [Änderung eines Vertrags](doc:open-items#änderung-eines-vertrags) gefragt werden.

## Die Werte eines Dokuments

Unter *Werte*, bei den Terminen, steht, was das Dokument außer seinem Betrag nennt, etwa den Vertragswert und den Rückkaufswert einer
Standmitteilung. Welche Werte es gibt, hängt von seiner Art ab; die Administratoren
[bestimmen](doc:admin/documents/kinds#die-werte) sie. Hat das Dokument keine, fehlt die Tabelle.

Fehlt ein Wert oder wurde er falsch gelesen, drücken Sie *Bearbeiten*:

- **Berichtigen:** Drücken Sie am Anfang seiner Zeile *Detail*, tragen Sie ein, was zu ihm gehört, also die Zahl mit ihrer Einheit, das Datum
  oder den Text, und drücken Sie *OK*.
- **Hinzufügen:** Drücken Sie *Hinzufügen*, wählen Sie in der neuen Zeile den *Namen* und fahren Sie mit *Detail* fort. Ohne Art ist kein
  Name zu wählen.
- **Entfernen:** Drücken Sie am Ende seiner Zeile *Löschen*.

*Speichern* speichert die Werte mit dem Dokument.

Ändern Sie die Art selbst, bleiben die Werte, wie sie sind, bis das Dokument [erneut gelesen](doc:filing#erneut-lesen) wird.

## Seiten bearbeiten

*Seiten bearbeiten* im Menü *Mehr* des Dokuments zeigt kleine Bilder aller Seiten. Unter jeder Seite stehen Schaltflächen:

- *Nach vorn* und *Nach hinten* ändern die Reihenfolge.
- *Drehen* dreht die Seite um ein Viertel im Uhrzeigersinn.
- *Neues Dokument ab hier* macht aus dieser und den folgenden Seiten ein eigenes Dokument. Drücken Sie noch einmal, um das
  zurückzunehmen.
- *Löschen* entfernt die Seite. In jedem Dokument muss mindestens eine Seite bleiben.

Geändert wird erst etwas, wenn Sie *Speichern* drücken. Haben Sie Seiten gelöscht, werden Sie vorher gefragt: Die Datei, wie sie
vorher war, wird **nicht aufgehoben**.

Nach dem Drehen, Verschieben und Löschen bleiben die Angaben zum Dokument, wie sie sind. Soll es neu gelesen werden, wählen Sie
*Erneut lesen*. Haben Sie aus einem Dokument mehrere gemacht, bleibt der erste Teil das bisherige Dokument. Die anderen sind neue
Dokumente in denselben Akten, und alle werden neu gelesen.

Ein Bild zählt als Dokument mit einer Seite. Speichern Sie eine Änderung, wird daraus eine PDF-Datei.

Den Befehl gibt es nicht, solange das Dokument gelesen wird oder seine Angaben bearbeitet werden. Die Seiten einer PDF-Datei, die
digital signiert, mit einem Passwort geschützt oder beschädigt ist, lassen sich nicht ändern; eine Meldung sagt es.

## Mehrere Dokumente auf einmal

Auf den Seiten *Eingang*, *Akten* und *Suche* können Sie mehrere Dokumente auswählen und zusammen bearbeiten:

- Setzen Sie bei den Dokumenten den Haken, oder klicken Sie sie mit gedrückter Taste *Strg* an. Ein Klick mit gedrückter
  *Umschalttaste* wählt alle vom letzten bis zu diesem.
- Das Kästchen im Kopf der Liste oder *Strg+A* wählt alles, was die Liste zeigt. Filtern Sie also zuerst, und wählen Sie dann alle.

Die Anzahl der gewählten Dokumente und die Befehle dafür stehen neben der Liste, auf der Seite *Akten* darüber:

- *Akte zuordnen* legt sie in eine Akte. In ihren anderen Akten bleiben sie, außer Sie setzen den Haken bei *Aus den bisherigen
  Akten herausnehmen*. [Kennzeichen](doc:dossiers#kennzeichen) lernt die Akte hier nicht; das geht mit einem einzelnen Dokument.
- *Schlagwörter* gibt allen [Schlagwörter](doc:tags) oder nimmt sie ihnen. Ihre übrigen Schlagwörter bleiben.
- *Als ZIP exportieren* gibt Ihnen eine Datei mit den Dateien aller gewählten Dokumente.
- *Erneut lesen* im Menü *Mehr* lässt ihre Dateien [ganz neu lesen](doc:filing#erneut-lesen). Sie werden vorher gefragt: Titel und Angaben
  werden ersetzt, auch was Sie selbst eingetragen haben. Dateien, die die Anwendung nicht lesen kann, und Dokumente, die noch gelesen werden,
  bleiben unberührt.
- *In anderen Bereich verschieben* und *Dokumente löschen* stehen auch im Menü *Mehr*. Vor dem Löschen werden Sie gefragt und sehen die
  Anzahl. Sie können sie [wiederherstellen](#wiederherstellen), alle auf einmal.

**Bearbeitet wird nur, was die Liste zeigt.** Blendet ein Filter ein gewähltes Dokument aus, bleibt es, wie es ist, und wird nicht
mitgezählt.

Ist etwas für einige der Dokumente nicht möglich, sehen Sie vorher, für wie viele und warum, etwa weil der andere Bereich die Datei
schon hat. Die übrigen werden bearbeitet.

Auf dem Handy wählen Sie immer nur ein Dokument.

## Verschieben und löschen

Beide Befehle stehen im Menü *Mehr* des Dokuments.

- *In anderen Bereich verschieben* bringt es in einen anderen [Bereich](doc:areas). Den Befehl gibt es, wenn Sie auf mehrere
  Bereiche Zugriff haben.
- *Dokument löschen* löscht das Dokument samt Datei, aus allen Akten. Das geschieht **sofort und ohne Rückfrage**, aber Sie
  können es [wiederherstellen](#wiederherstellen). Nur bei einem Auszug, dessen Zahlungen gebucht sind, werden Sie [gefragt](doc:statements#einen-auszug-löschen), und bei einer
  Rechnung, zu der es Zahlungen gibt: Die Zahlungen bleiben gebucht und haben dann keine Rechnung mehr. Soll ein Dokument nur aus einer Akte heraus, entfernen Sie diese Akte mit
  *Bearbeiten*.

## Wiederherstellen

Wählen Sie im Menü *Mehr* über den Dokumenten *Gelöschte Dokumente*, auf der Seite *Eingang*, *Akten*, *Suche* oder *Termine*. Sie sehen die gelöschten
Dokumente des Bereichs, das letzte zuerst, und wer sie wann gelöscht hat. Wo ein Dokument gelöscht wurde, ist gleich: hier, im
[Dateimanager](doc:file-manager) oder durch [Albert](doc:albert). Alle, die Zugriff auf den Bereich haben, sehen sie.

Wählen Sie ein Dokument aus und drücken Sie *Wiederherstellen*. Es kommt mit seiner Datei, seinen Akten, seinem Korrespondenten und
seinen Schlagwörtern zurück. Die Zahlungen einer Rechnung finden sie wieder.

- **Sie haben 90 Tage Zeit.** Danach verschwindet ein gelöschtes Dokument innerhalb einer Woche aus der Liste und ist
  endgültig weg. Ihr Administrator kann eine andere Frist einstellen.
- **Was in einem Schritt gelöscht wurde, kommt in einem Schritt zurück.** Die Liste sagt das, etwa *Mit 11 weiteren*.
- Eine Akte, ein Korrespondent, eine Art oder ein Schlagwort, das inzwischen gelöscht wurde, fehlt, ebenso ein Wert, den seine Art nicht mehr hat. Ein Dokument ganz ohne Akte ist im Eingang.
- Ein Dokument, das beim Löschen noch auf das Lesen gewartet hat, wartet wieder.
- Hat jemand dieselbe Datei inzwischen wieder hinzugefügt, sehen Sie den Titel jenes Dokuments und können das alte nicht
  wiederherstellen.
- Wurde im selben Schritt noch etwas anderes geändert, etwa durch ein Skript, lässt sich das Dokument hier nicht wiederherstellen.
  Wer das getan hat, kann den ganzen Schritt im Benutzermenü unter *Meine letzten Änderungen* zurücknehmen.

Dokumente, die gelöscht wurden, bevor es diese Liste gab, stehen nicht darin. Löschen schafft erst dann Platz, wenn das Dokument
endgültig weg ist. Wird ein Bereich gelöscht, lassen sich seine gelöschten Dokumente nicht mehr
wiederherstellen.

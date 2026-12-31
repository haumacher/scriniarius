---
description: Konten und Zahlungen von Akten - einer Akte ein Konto geben, eine Zahlung eintragen, sie einem Konto zuordnen, sie auf mehrere aufteilen, offene Zahlungen, die Rechnung zu einer Zahlung, was eine Akte in jedem Jahr gekostet hat, Zahlungen und Konten löschen.
order: 45
---

# Konten und Zahlungen

Eine Akte kann ein Konto haben. Neben ihren Dokumenten steht dann, was gezahlt wurde: was die Reparaturen am Haus gekostet haben oder
was auf dem Girokonto ist. Eine Akte ohne Konto bleibt, wie sie ist.

Eine Zahlung hat zwei Seiten: woher das Geld kommt und wofür es ist. Sie zahlen im Baumarkt 80 €: „Girokonto“ hat 80 € weniger,
„Reparaturen“ hat 80 € mehr.

## Einer Akte ein Konto geben

Setzen Sie beim Anlegen einer [Akte](doc:dossiers#eine-akte-anlegen) den Haken bei *Mit Konto*. Bei einer vorhandenen wählen Sie im Menü
*Mehr* den Befehl *Akte bearbeiten*, drücken *Bearbeiten*, setzen den Haken und drücken *Speichern*.

- *Währung* ist ein Kürzel wie EUR. Eine Zahlung bleibt innerhalb einer Währung.
- *Hat einen Saldo* ist für ein Bankkonto: das Geld, das Sie haben. Es ist auch für Geld, das Sie verliehen haben, etwa „Geliehen an Toni“:
  Das ist keine Ausgabe, und der Saldo sagt, was noch zurückkommt. Lassen Sie es bei einem Konto leer, das sammelt, was etwas kostet, etwa „Reparaturen“. Bei einem [Darlehen](doc:contracts#darlehen) ist es von selbst gesetzt: das Geld, das Sie schulden.
- *IBAN* ist die Ihres Bankkontos. An ihr finden die [Auszüge der Bank](doc:statements) ihr Konto.
- *Inhaber* sind die Personen, denen das Konto gehört.

Im Baum zeigt die Währung hinter dem Namen, dass eine Akte ein Konto hat.

## Die Zahlungen einer Akte

Wählen Sie eine Akte mit Konto aus, dann sehen Sie ihre *Zahlungen*, die letzte zuerst. *Dokumente* über der Liste zeigt die Dokumente. Der
Saldo in jeder Zeile ist der des Kontos nach der Zahlung, auch wenn Sie die Liste filtern oder anders sortieren. *Andere Konten* sind die andere Seite der Zahlung; ein Klick führt dorthin.

Ein Doppelklick auf eine Zahlung öffnet sie. Das tut auch der Pfeil am Ende der Zeile. Auf dem Handy tippen Sie sie an. Mit *Bearbeiten*
berichtigen Sie die Werte.

Sind [Auszüge der Bank](doc:statements) gebucht, stehen dort auch der Anfangssaldo und, in Rot, was fehlt.

## Eine Zahlung eintragen

1. Wählen Sie die Akte aus und drücken Sie *Zahlung eintragen*.
2. Wählen Sie *Ausgegeben* oder *Eingenommen* und geben Sie den *Betrag* ein, immer ohne Vorzeichen.
3. *Bankkonto oder Kasse* sagt, woher das Geld kommt oder wohin es geht. *Wofür* ist das Konto, für das die Zahlung ist. Wissen Sie es noch
   nicht, lassen Sie es leer.
4. Wählen Sie die *Rechnung*, wenn Sie sie haben. Die Liste bietet die Dokumente der gewählten Akten an und die der letzten zwölf Monate.
5. Drücken Sie *Eintragen*.

## Offene Zahlungen

Eine Zahlung ist *Offen*, solange ein Teil von ihr nicht zugeordnet ist. Die Liste des Bankkontos kennzeichnet sie.
Die offenen Zahlungen aller Konten eines Bereichs stehen unter [Offene Punkte](doc:open-items).

Wählen Sie eine oder mehrere Zahlungen, drücken Sie *Konto zuordnen* und wählen Sie das Konto. Mit der Maus ziehen Sie sie stattdessen im
Baum auf die Akte. *Zuordnung entfernen* macht sie wieder offen. Steht in der Auswahl kein passendes Konto, legen Sie zuerst eine Akte
[mit Konto](#einer-akte-ein-konto-geben) an, etwa „Lebensmittel“.

Auf der Seite des Kontos, dem eine Zahlung zugeordnet ist, ändern beide Befehle nur den Teil, der dort liegt. Auf der Seite des Bankkontos
ändern sie die ganze Zahlung. Ist sie aufgeteilt, werden Sie vorher gefragt.

## Zahlungen von selbst zuordnen

Eine Zahlung gehört in die Akte, deren [Kennzeichen](doc:dossiers#kennzeichen) zu ihr passen. Ist es genau eine mit einem Konto, wird sie dort
gebucht. Passt keine oder passen mehrere, bleibt sie offen, und [Sie entscheiden](doc:open-items#zahlung-ohne-zuordnung).

Das Kennzeichen kann die Akte aus einer Zahlung lernen: Ordnen Sie eine Zahlung zu, fragt Scriniarius im selben Dialog, ob solche Zahlungen immer auf
dieses Konto gehören. Mit *Ja, immer* sehen Sie, auf wie viele andere offene Zahlungen das passt. Sie werden gleich mit zugeordnet, neue später
von selbst.

- *Erkannt an* steht bei einer Abbuchung zur Wahl. Die *Mandats-ID* steht für einen Vertrag, auch wenn der Empfänger mehrere mit Ihnen hat, etwa für
  drei Handys. Bei einer Kartenzahlung im Laden hat jeder Einkauf seine eigene: Nehmen Sie dann den Empfänger.
- *Name enthält* ist der Teil des Empfängers, auf den es ankommt. Er muss als ganzes Wort vorkommen; Groß- und Kleinschreibung
  spielt keine Rolle.
- Ohne den Haken wird nichts gemerkt, und die Frage kommt beim nächsten Mal wieder.
- Gemerkt wird ein Kennzeichen der Akte. Auch Dokumente dieses Korrespondenten oder mit dieser Mandats-ID kommen dann dorthin.
  Soll das nicht mehr gelten, entfernen Sie das Kennzeichen mit *Akte bearbeiten*. Zugeordnete Zahlungen bleiben, wo sie sind.

## Nur Zahlungen mit einem bestimmten Verwendungszweck

Ihr Arbeitgeber zahlt das Gehalt, erstattet aber auch Auslagen. Dafür hat ein Kennzeichen auch *Verwendungszweck enthält* und
*Verwendungszweck enthält nicht*, im Dialog nach *Ja, immer* und unter *Akte bearbeiten*. Geben Sie beim Gehalt „Auslagen“ als das an, was
nicht enthalten ist, oder „Gehalt“ als das, was enthalten ist. Der Dialog sagt, auf wie viele offene Zahlungen das passt.

- Es genügt, wenn der Text irgendwo im Verwendungszweck vorkommt; Groß- und Kleinschreibung spielt keine Rolle.
- Der Text kann ein regulärer Ausdruck sein: „Gehalt|Bonus“ passt auf beide Wörter, „Gehalt \d\d/\d{4}“ nur auf ein Gehalt mit seinem Monat.
- Beides gilt nur für Zahlungen. Dokumente des Korrespondenten kommen in die Akte, was immer hier steht.
- Was nicht vorkommen darf, genügt nicht allein: Das Kennzeichen braucht auch einen Korrespondenten, eine Nummer oder das, was enthalten ist.

## Eigene Kennzeichen

Kennzeichen, die Sie selbst eintragen, wirken genauso: ein Korrespondent auf den Empfänger, eine Nummer auf den Verwendungszweck und die
Referenzen der Bank. Passen mehrere Konten, [entscheiden Sie](doc:open-items#zahlung-ohne-zuordnung).

An der Zahlung steht, warum sie dort ist, etwa *Automatisch zugeordnet: Lebensmittel, wegen Supermarkt Musterkorb*. Stimmt es nicht, ordnen
Sie sie anders zu oder entfernen Sie die Zuordnung. Was Sie entschieden haben, ändert Scriniarius nicht mehr.

Kommt eine Zahlung regelmäßig, etwa für Strom oder eine Versicherung, legen Sie einen [Vertrag](doc:contracts) an. Er ordnet zu und sagt, was
ausgeblieben ist.

## Eine Zahlung aufteilen

Oft ist eine Zahlung für mehreres: 50 € von den 80 € für die Reparaturen, 30 € für den Gartenstuhl.

1. Wählen Sie die Zahlung und drücken Sie *Aufteilen*. In der ersten Zeile steht der ganze Betrag.
2. Geben Sie den Betrag des ersten Kontos ein und verlassen Sie das Feld. *Noch zuzuordnen* zeigt, was fehlt.
3. Drücken Sie *Zeile*. In der neuen Zeile steht, was übrig ist. Wählen Sie ihr Konto.
4. Drücken Sie *Übernehmen*. Das geht nur, wenn nichts übrig ist.

Bei „Reparaturen“ steht die Zahlung nun mit 50,00, *von 80,00*. Auf dem Bankkonto bleibt sie eine Zeile.

Mit *Aufteilen* ändern Sie die Teile auch später. Entfernen Sie Zeilen, bis eine übrig ist, dann ist die Zahlung nicht mehr aufgeteilt.

Ändern Sie den Betrag einer aufgeteilten Zahlung, bleiben ihre Teile, wie sie sind. Der Unterschied ist offen, bis Sie sie neu aufteilen.

## Die Rechnung

Ist eine Zahlung auf dem Konto einer [Akte](doc:dossiers) gebucht, sucht Scriniarius in dieser Akte die Rechnung dazu, egal ob die Zahlung oder die
Rechnung zuerst da war und ob Sie die Zahlung zugeordnet haben oder ein Kennzeichen. In anderen Akten wird nicht gesucht.

- **An der Rechnungsnummer:** Die Rechnung ist das Dokument, dessen *Rechnungsnummer* im Verwendungszweck steht.
- **An der Mandats-ID und dem Tag:** Kündigt ein Brief eine Abbuchung an, ohne eine Rechnungsnummer zu nennen, muss er die Mandats-ID der Abbuchung nennen und
  ihr Tag muss unter *Fällig* stehen.
- **Nur, wenn es eindeutig ist:** Passen zwei Dokumente oder gibt es an dem Tag zwei Abbuchungen mit dieser Mandats-ID, wird nichts verknüpft. Wählen Sie
  die Rechnung dann mit *Bearbeiten* an der Zahlung.

Der Betrag entscheidet nicht, welche Rechnung es ist. Er sagt nur, ob sie ganz bezahlt ist.

- **Skonto:** Nennt die Rechnung Skonto und kommt die Zahlung rechtzeitig, zählt der verminderte Betrag als ganz bezahlt.
- **Teilzahlungen:** Eine Rechnung kann mehrere Zahlungen haben. Am Dokument steht, was noch offen ist oder zu viel war. Müssen Sie den Rest nicht mehr
  zahlen, wählen Sie *Als bezahlt markieren*.
- **Andere Akte:** Verschieben Sie die Rechnung, geht die Zahlung mit. Nehmen Sie sie aus der Akte heraus, ist die Zahlung wieder offen und
  behält ihre Rechnung.
- **Geld, das Sie bekommen,** wird von selbst nur mit einem Guthaben verbunden. Am Dokument steht dann *Erstattet am*.

Eine geöffnete Zahlung führt mit einem Link zu ihrer *Rechnung*, und am Dokument stehen unter *Bezahlt durch* die Zahlungen dazu. Wählen Sie die
Rechnung einer offenen Zahlung selbst, wird diese auf das Konto der Akte gebucht, in der die Rechnung liegt. Was dafür fehlen kann, steht unter
[Offene Punkte](doc:open-items#kein-konto-für-die-rechnung).

### Ist die Rechnung bezahlt?

Das steht am Dokument unter *Bezahlt* und in den Listen in der Spalte *Bezahlt*: *Offen*, *Rest offen* mit dem Betrag, *Bezahlt am* mit dem Tag oder *Wird
abgebucht*. Es folgt aus den Zahlungen.

Steht die Zahlung nicht in Scriniarius, etwa weil jemand anderes bezahlt hat, wählen Sie im Menü *Mehr* des Dokuments *Als bezahlt markieren*.
*Doch nicht bezahlt* nimmt das zurück, auch einen Rest, den Sie erlassen haben.

## Bargeld

Bargeld ist ein Konto wie jedes andere. Legen Sie eine Akte „Bargeld“ mit Konto an, ohne *Hat einen Saldo*. Ordnen Sie ihr die Abhebungen am
Geldautomaten zu, auf Wunsch *immer*: Als Name genügt „Geldautomat“.

Haben Sie eine Rechnung bar bezahlt, wählen Sie im Menü *Mehr* des Dokuments *Bar bezahlt*. *Datum* und *Betrag* sind ausgefüllt. *Vom Konto* ist das,
von dem Sie zuletzt bar bezahlt haben. Beim ersten Mal wählen Sie es selbst oder legen es mit *Neues Konto dafür anlegen* gleich an.

Die Zahlung wird vom Bargeld auf das Konto der Akte gebucht, in der die Rechnung liegt. Was auf „Bargeld“ übrig bleibt, haben Sie für etwas anderes
ausgegeben oder noch im Portemonnaie.

- **Weniger bezahlt:** Der Rest der Rechnung bleibt offen, es sei denn, es ist das Skonto und Sie waren rechtzeitig.
- **Doch nicht bar bezahlt:** Löschen Sie die Zahlung. Der Betrag ist wieder auf „Bargeld“ und die Rechnung offen.
- **Die Rechnung steht auch auf einem Auszug:** Nennt die Zahlung dort ihre Nummer, steht am Dokument, wie viel es zu viel war. War die
  Barzahlung ein Irrtum, löschen Sie sie.

## Eine Zahlung in weiteren Akten

Eine Zahlung kann auch in einer Akte liegen, ohne dort gebucht zu sein, etwa im Steuerjahr. Ziehen Sie sie auf eine Akte ohne Konto,
oder wählen Sie mit *Bearbeiten* unter *Weitere Akten*. Die Akte führt sie mit ihrem ganzen Betrag auf, und eine
ohne Konto zählt jedes Jahr zusammen. Gebucht bleibt die Zahlung, wo sie war.

## Ein Konto unterteilen

Wird „Reparaturen“ zu lang, legen Sie die Unterakten „Dach“ und „Heizung“ mit je einem Konto an. Wählen Sie in „Reparaturen“ die Zahlungen
aus und ordnen Sie sie einem der beiden zu. Ihre Rechnungen bleiben verknüpft.

## Was eine Akte gekostet hat

Eine Akte mit Konten in ihren Unterakten, etwa „Haus“, hat eine *Auswertung*: eine Zeile für jede Akte direkt darunter, mit allem, was sie enthält,
und eine Spalte für jedes Jahr. Hat die Akte selbst ein Konto, steht die Auswertung neben ihren *Zahlungen*. Was direkt in ihr gebucht ist, hat dort
eine eigene Zeile.

Ein Klick auf eine Zahl zeigt die Zahlungen, aus denen sie besteht, und von dort jede Zahlung. Auf dem Handy wählen Sie das Jahr und tippen eine Zeile an.

- **Jede Zahlung zählt einmal,** auch wenn sie oder ihre Rechnung in mehreren Akten liegt. Sie zählt dort, wo sie gebucht ist. Liegt sie nur
  in einer Akte, zählt sie dort mit ihrem ganzen Betrag.
- **Ausgaben und Einnahmen** stehen beide ohne Vorzeichen da und haben je eine Summe. Eine Erstattung vermindert die Ausgaben.
- **Stand am Ende des Jahres** ist, was Bankkonten, [Darlehen](doc:contracts#darlehen) und [Wertpapiere](doc:portfolio) haben oder schulden. Das ist keine Ausgabe
  und in keiner Summe enthalten. Ist der Kurs eines Wertpapiers nicht bekannt, bleibt der Betrag leer, und ein Hinweis sagt, warum.
- **Darlehen:** Die Raten sind keine Ausgabe, die Zinsen schon. Was die Bank noch nicht genannt hat, ist berechnet; der Hinweis sagt es.
- **Unerklärt,** in Rot, ist, was auf einem Bankkonto fehlt, weil ein Auszug fehlt. Es ist in keiner Summe enthalten. Laden Sie den
  [Auszug](doc:statements) hoch, dann ist es weg.
- **Das laufende Jahr** sagt, bis zu welchem Tag etwas bekannt ist. Zahlungen, die nur erwartet werden, zählen nicht.

Eine Akte ohne Konten darunter zeigt die Zahlungen, die in ihr liegen oder deren Rechnung in ihr liegt, mit der Summe jedes Jahres.

Sie können auch den Assistenten Albert fragen: „Was haben wir 2025 für Strom bezahlt?“

## Löschen

*Zahlung löschen* im Menü *Mehr* einer geöffneten Zahlung löscht sie auf allen ihren Konten. Sie werden vorher gefragt; wiederherstellen lässt
sie sich nicht.

Um einer Akte das Konto zu nehmen, entfernen Sie den Haken bei *Mit Konto*. Vorher sehen Sie, wie viele Zahlungen danach offen sind. Auf ihren
anderen Konten bleiben die Zahlungen. Dasselbe geschieht, wenn Sie [die Akte löschen](doc:dossiers#eine-akte-löschen).

---
description: Depot - Wertpapiere mit ihrer Stückzahl, die erste Abrechnung, wie Abrechnung und Geld auf dem Bankkonto zusammenfinden, eine fehlende Abrechnung, was vorher schon da war, Splits und Überträge, verkaufte Wertpapiere, einen Kauf oder Verkauf von Hand eintragen.
order: 48
---

# Depot

Ein Depot ist eine [Akte](doc:dossiers) mit der Nummer, die Ihre Bank ihm gibt. Jedes Wertpapier ist eine Akte darunter, mit seinen Abrechnungen
und einer Liste aller Käufe, Verkäufe und Erträge. Sie tragen nichts ein, das tun die Dokumente der Bank.

## Die erste Abrechnung

Fügen Sie eine Abrechnung, einen Depotauszug oder einen Export hinzu wie jedes andere [Dokument](doc:adding). Hat noch kein Depot seine Nummer, wartet
es im Eingang. Drücken Sie *Neue Akte*: Name und Nummer sind ausgefüllt. *Anlegen* bucht es, und alles andere, das auf diese Nummer wartet.

Von da an wird jedes Dokument mit dieser Nummer von selbst gebucht. Ein neues Wertpapier bekommt seine Akte, ebenso *Erträge*, *Gebühren* und
*Steuern* unter dem Depot, sobald sie gebraucht werden. Sie können sie umbenennen oder mit *Akte bearbeiten* am Depot andere wählen.

Eine Akte, die Sie schon haben, wird mit *Ist ein Depot* unter *Akte bearbeiten* zum Depot.

## Abrechnung und Bankkonto

Die Abrechnung sagt, was gekauft wurde, der [Auszug des Bankkontos](doc:statements), dass das Geld geflossen ist. Beides ist eine Zahlung. Was zuerst
kommt, ist gleich, und ein paar Tage zwischen Kauf und Abbuchung stören nicht.

Solange der Auszug fehlt, steht am Kauf *Geld fehlt noch*. Die Stücke zählen schon. Sie müssen nichts tun.

Kommen mehrere Abbuchungen infrage, werden Sie [gefragt](doc:open-items#mögliches-doppel). Wurde die falsche genommen, öffnen Sie die Zahlung und
wählen Sie im Menü *Mehr* den Punkt *Abrechnung gehört nicht dazu*.

## Was Sie sehen

Die Seite des Depots zeigt die Wertpapiere mit ihrer Stückzahl, dem letzten bekannten Kurs, dessen Tag und dem Wert zu diesem Kurs. Der Kurs ist der
letzte, der in einem Dokument steht. Scriniarius fragt keine Börse nach Kursen.

Die Seite eines Wertpapiers hat eine Zeile für jeden Kauf, Verkauf und Ertrag: die Stücke, den Kurs, das Geld mit allen Gebühren und Steuern und
den Bestand danach. Der Tag ist der des Handels.

## Es fehlt eine Abrechnung

Jahresauszüge und Bewertungen sagen, wie viele Stücke Sie haben. Sie buchen nichts, aber Scriniarius vergleicht sie mit dem, was gebucht ist. Weicht die
Stückzahl ab, steht dort eine rote Zeile, etwa *Abrechnung fehlt* mit +7. Sie zählt von da an mit und verschwindet, wenn die Abrechnung
hinzukommt.

## Was vorher schon da war

Haben Sie vor Ihrem ersten Dokument gekauft, sind die Stücke des ersten Auszugs eine Zeile *Anfangsbestand*. Nennt das Dokument, was sie gekostet
haben, steht es dabei. Sonst weiß es niemand, und die Spalte bleibt leer. Fügen Sie die alten Abrechnungen hinzu, verschwindet die Zeile.

## Split, Übertrag, Umtausch

Mitteilungen über einen Split und über ein- oder ausgebuchte Stücke ändern die Stückzahl und kein Geld. Geht ein Fonds in einem anderen auf, schickt die
Bank zwei Mitteilungen. Daraus wird ein Eintrag, der bei beiden Wertpapieren steht.

## Verkauft

Sind alle Stücke verkauft, verschwindet das Wertpapier aus dem Baum und aus dem Depot. *Geschlossene anzeigen* über dem Baum und *Verkaufte anzeigen*
am Depot holen es zurück. Solange eine Abrechnung fehlt, bleibt es stehen.

## Von Hand eintragen

Für eine Bank, deren Dokumente nicht gelesen werden können, drücken Sie im Menü *Mehr* des Depots *Wertpapier hinzufügen* und dann *Kauf oder
Verkauf*. *Betrag mit allen Kosten* ist, was dem Bankkonto belastet oder gutgeschrieben wurde. Ist diese Zahlung schon da, wählen Sie sie statt eines
Kontos. Eine Abrechnung, die später hinzukommt, tritt an die Stelle dessen, was Sie eingetragen haben.

## Löschen und verschieben

Löschen Sie eine Abrechnung, geht ihr Kauf mit, und die Abbuchung ist wieder offen. Stellen Sie sie wieder her, finden beide wieder zusammen. In einen
anderen Bereich verschoben, wird sie dort gebucht, sobald dort ein Depot die Nummer hat. Dasselbe Dokument, zweimal hinzugefügt, wird einmal gebucht.

---
description: Die Seite Parser - welche Dokumente von Banken gelesen werden können, einen vom Sprachmodell geschriebenen Parser prüfen und freigeben, neu schreiben lassen, abschalten, ein Dokument bestätigen, das anders aussieht.
order: 20
---

# Parser

Ein Parser liest die [Auszüge](doc:statements) einer Bank ohne das Sprachmodell. Einige gehören zur Anwendung. Weitere schreibt das Sprachmodell,
wenn jemand [einen anfordert](doc:open-items#kein-parser). Sie werden für nichts verwendet, bis ein Administrator sie hier freigibt. Die Zahl an
der Seite sagt, wie viele warten.

Wählen Sie einen Parser aus, um sein Skript zu sehen und woran er ein Dokument erkennt. Die der Anwendung lassen sich nicht ändern. Sie kommen
mit einer neuen Version. Liest einer von ihnen ein Dokument falsch, lassen Sie [einen eigenen schreiben](#einen-parser-der-anwendung-ersetzen).

## Einen Parser freigeben

Die Anwendung hat den Parser schon geprüft: Alles, was zum Buchen nötig ist, ist da, die Beträge gehen auf, und nichts aus dem Dokument steht im
Parser. Ob die richtigen Wörter an der richtigen Stelle stehen, sehen nur Sie: Dokumente, die so aussehen wie dieses, werden ohne Rückfrage gebucht.

1. Wählen Sie den Parser aus. Unter seinem Zustand steht, was er in dem Dokument liest, für das er geschrieben wurde, so wie es gebucht wird.
2. Öffnen Sie das Dokument bei *Geschrieben für* und vergleichen Sie:
   - bei einem Konto den Zeitraum, die Salden und die Zahlungen mit ihren Vorzeichen
   - bei einem Kauf, einem Verkauf oder einem Ertrag das Wertpapier, die Stücke, den Kurs, den Bruttobetrag, jede Gebühr und Steuer, den Nettobetrag und
     den Zahltag
   - bei einem Depot die Positionen und den Gesamtwert
   - bei einem Dokument mit mehreren Abrechnungen, ob jede davon da ist
3. Sehen Sie sich *Andere Dokumente des Bereichs* an. Der Parser passt zu ihnen und wurde an ihnen ausprobiert.
   Wird eines nicht vollständig gelesen, können Sie den Parser trotzdem freigeben: Aus diesem Dokument wird nichts gebucht. Hat es dieselbe Form, ist *Neu schreiben*
   besser.
4. Steht dort *Dieser Parser verzichtet auf einige Angaben*, hat das Sprachmodell keinen Weg gefunden, sie zu lesen, etwa eine Kontonummer, die nur
   zum Teil gedruckt ist. Die Beträge werden ohne sie genauso gebucht. Fehlt das Konto oder das Depot, zählt das der Akte, in der das
   Dokument liegt. Brauchen Sie eine davon, sagen Sie bei *Neu schreiben*, wo sie steht.
5. Drücken Sie *Freigeben*.

Fehlt etwas, das zum Buchen nötig ist, sagt die Seite, was, und der Parser lässt sich nicht freigeben. Das gilt auch für Parser, die eine frühere
Version geschrieben hat und die noch warten. Was schon freigegeben ist, bleibt in Verwendung.

Druckt ein Dokument ein weiteres Wertpapier, eine weitere Abrechnung oder einen weiteren Umsatz, den der Parser nicht gelesen hat, wird nichts daraus gebucht. Ist es das
Dokument, für das der Parser geschrieben wurde, wird er nicht zur Freigabe angeboten. Das kann auch ein Dokument treffen, das ein zweites
Wertpapier nur nennt, wenn es außerhalb des Fließtexts steht. Lassen Sie den Parser dann neu schreiben, und sagen Sie dazu, was es mit dem anderen Wertpapier
auf sich hat.

Nichts gebucht wird auch, wenn ein Betrag mit einem Minus gedruckt ist, das dort nicht hingehört, wenn die Abrechnungen eines Dokuments zu mehreren
Depots oder Konten gehören und wenn die Umsätze eines Kontos in einer anderen Währung als EUR sind.

Von da an gilt der Parser in allen [Bereichen](doc:areas). Die Dokumente, denen ein Parser fehlt, werden von selbst erneut gelesen und gebucht,
wenn er passt.

Administratoren haben Zugriff auf alle Bereiche. Bei der Freigabe sehen sie deshalb auch das Dokument, für das der Parser geschrieben wurde.

## Neu schreiben lassen

Stimmt etwas nicht, drücken Sie *Neu schreiben* und sagen Sie, was: *Der Empfänger steht in der zweiten Zeile.* Auch der neue Parser wartet auf
seine Freigabe. Ist der bisherige in Verwendung, bleibt er es bis dahin. Von Hand lässt sich ein Skript nicht ändern.

Sind nur ein oder zwei Werte falsch, geht es mit [Albert](doc:albert#einen-parser-korrigieren) schneller: Öffnen Sie ein Dokument mit dem falschen Wert und sagen Sie, was nicht
stimmt. Albert ändert nur diese Angaben und lässt den Rest, wie er ist. Darum bitten kann jeder, der das Dokument ändern darf.

## Einen korrigierten Parser freigeben

Ersetzt ein Parser einen freigegebenen, weil Albert ihn korrigiert hat oder er neu geschrieben wurde, steht das oben auf der Seite in einem Kasten:
welche Angaben er anders liest, wie viele Dokumente der bisherige gelesen hat und was aus ihnen wird. Öffnen Sie darunter *Was
sich in den Dokumenten ändert*, um jeden Wert zu sehen, den bisherigen und den neuen, und ob sich das Dokument von selbst ändert oder fragt. Sind es viele
Dokumente, werden dafür nur die neuesten verglichen, und der Kasten sagt, wie viele nicht. Wer Albert um die Korrektur gebeten hat, erfährt nur von den
Dokumenten, auf die er Zugriff hat.

Mit der Freigabe wird der bisherige Parser abgeschaltet, und jedes seiner Dokumente wird im Hintergrund einmal erneut gelesen, noch vor allen anderen:

- **Nur Texte und Tage werden anders gelesen**: Das Dokument ändert sich von selbst. Seine Zahlungen bleiben dieselben und bekommen die neuen Texte und Tage. Was
  jemand von Hand ergänzt oder geändert hat, bleibt, etwa eine Notiz, der Vertrag, dem eine Zahlung zugeordnet ist, oder ein berichtigter Empfänger. Steht dieselbe
  Zahlung in einem anderen Dokument anders, bleibt die Zahlung, wie sie ist. Eine Zahlung, die jemand gelöscht hat, kommt nicht wieder.
  [*Erneut lesen*](doc:filing#erneut-lesen) bringt sie zurück. Liest der neue Parser in ihrer Zeile einen anderen Betrag, ist diese Zeile neu, und das Dokument fragt.
- **Ein Betrag, ein Konto, eine Stückzahl oder die Zahl der Zeilen ist eine andere**: Das Dokument bleibt so gebucht, wie es ist, und ist ein
  [offener Punkt](doc:open-items#dokument-anders-gelesen). Dort vergleicht jemand beides und lässt es neu buchen oder so, wie es ist.
- **Der neue Parser liest es nicht vollständig, oder niemand hat seine Texte bestätigt**: Es bleibt so gebucht, wie es ist, und sagt das selbst. *Erneut lesen*
  versucht es noch einmal und bringt es zu den offenen Punkten, wenn es zu bestätigen ist.

Wird ein solches Dokument erneut gelesen und passt ein anderer Parser als der an der Stelle des bisherigen, etwa einer der Anwendung, liest es dieser. Das
Dokument sagt das, und *Parser* unter *Angaben der Bank* nennt ihn.

Was für den bisherigen Parser bestätigt ist, ist es auch für den neuen, solange beide für dieselbe Art von
Dokument sind.

War die Korrektur ein Fehler? Wählen Sie den bisherigen Parser aus und drücken Sie *Freigeben*. Der korrigierte wird abgeschaltet, und für seine
Dokumente gilt dasselbe: Texte und Tage ändern sich zurück, und die anderen fragen. Was so gelassen wurde, wie es gebucht war, stimmt wieder. Die Seite zeigt vorher, was
sich dadurch ändert.

## Abschalten und löschen

*Abschalten* beendet die Verwendung eines Parsers. Was gebucht ist, bleibt. Sie können ihn wieder freigeben, und ein anderer, der inzwischen an
seiner Stelle freigegeben wurde, wird dann abgeschaltet. *Löschen* entfernt ihn endgültig. Das wird abgelehnt, solange Dokumente so gebucht
sind, wie er sie gelesen hat, und es einen anderen Parser an seiner Stelle gibt. Um eine schlechte Korrektur loszuwerden, geben Sie erst den bisherigen Parser frei,
buchen Sie die Dokumente neu, die danach fragen, und löschen Sie dann den korrigierten.

## Einen Parser der Anwendung ersetzen

Öffnen Sie ein Dokument, das er falsch liest, und wählen Sie im Menü *Mehr* den Befehl *Parser schreiben lassen*. Das können nur
Administratoren. Geben Sie den neuen Parser hier frei, hat er Vorrang vor dem der Anwendung. Das Dokument wird erneut gelesen, ebenso die
derselben Form, die noch nicht gebucht sind. Was aus anderen gebucht ist, bleibt. Ist das Dokument selbst gebucht und würde eine Zahlung verschwinden, zu der jemand etwas
ergänzt hat, bleibt es ebenfalls und wird ein [offener Punkt](doc:open-items#dokument-anders-gelesen).

Gehen bei einem Dokument die Prüfungen des einen Parsers nicht auf, die des anderen aber schon, wird der andere verwendet.

Auch eine neue Version von Scriniarius kann einen Parser für dieselben Dokumente mitbringen. Der freigegebene bleibt in Verwendung. Wählen Sie ihn
aus, sehen Sie einen Hinweis auf den der Anwendung. Um diesen zu verwenden, schalten Sie den freigegebenen ab.

## Ein Dokument bestätigen

Mit der Freigabe eines Parsers ist das Dokument bestätigt, für das er geschrieben wurde. Von da an wird ein Dokument nur dann von selbst gebucht, wenn
es so aussieht wie ein bestätigtes: Neben seinen Werten druckt es nichts, was nicht in einem davon stand. Ein Verkauf, den ein Parser für Käufe liest, eine
Stornierung oder ein Konto in einer anderen Währung hat irgendwo einen anderen Text, also wird nichts daraus gebucht. Das Dokument steht mit den neuen Texten unter
[Offene Punkte](doc:open-items#dokument-nicht-gebucht), ebenso eines einer Art, die Sie noch nicht gesehen haben, etwa wenn in einem Export ohne Salden zum ersten Mal Geld hereinkommt.

1. Vergleichen Sie die Art, die Beträge und ihre Vorzeichen mit dem Dokument, und sehen Sie sich *Neue Texte* an, dort stehen alle vollständig. Ist es noch das, wofür der Parser es hält?
2. Wenn ja, drücken Sie *Bestätigen*. Diesen Knopf sehen nur Administratoren. Das Dokument wird gebucht, ebenso andere, die auf dasselbe gewartet haben. Seine Texte sind von da an in allen
   Bereichen bekannt, aber niemand in einem anderen Bereich bekommt sie zu sehen.
3. Ist es etwas anderes, drücken Sie *Parser schreiben lassen*. Das Dokument bekommt einen eigenen Parser.

Rechnen Sie am Anfang mit einigen Rückfragen, etwa beim ersten Dokument mit einer weiteren Steuer oder zu einem zweiten Wertpapier, und mit einer, wenn eine Bank ihr Formular ändert. Namen, Nummern, Tage und die Zeilen
einer Tabelle sind keine Texte der Bank. Bei Auszügen eines Kontos, deren Salden und Umsätze aufgehen, wird nie gefragt.

Die Texte liegen beim bestätigten Dokument. Löschen Sie es, fragt der Parser erneut. Was ein Parser vor dieser Version gebucht hat, gilt als bestätigt.

## Wenn kein Parser zustande kommt

- **Kein Sprachmodell:** Richten Sie zuerst eines ein. Bis dahin kann niemand einen Parser anfordern.
- **Das Dokument ist zu lang:** Das Sprachmodell bekommt nur den Anfang. Ist auch der zu viel, lassen Sie den Parser für einen kürzeren Auszug
  derselben Bank schreiben, dann liest er auch den langen.
- **Das Dokument lässt sich nicht buchen,** etwa eine Einladung oder eine Kostenaufstellung: Dafür wird kein Parser geschrieben.
- **Kein Parser besteht die Prüfungen:** Öffnen Sie das Dokument. *Versuche des Sprachmodells* zeigt zu jedem, welche Werte er
  nicht richtig gelesen hat und was sonst falsch war, und sein Skript. Das Sprachmodell hat bis zu acht Versuche. Nach dreien hintereinander, die
  nicht besser sind als ein früherer, ist Schluss. Fehlen einem Versuch nur Angaben, von denen keine Prüfung und kein Betrag abhängt, besteht er ohne sie, und der
  Versuch sagt, welche.
  Versuchen Sie es erneut oder nehmen Sie ein stärkeres Sprachmodell.
  Für ein einzelnes Dokument lässt sich stattdessen das [Formular ausfüllen](doc:open-items#formular-bestätigen).

Es hilft, wenn der Absender der Dokumente eingetragen ist: Das Sprachmodell bekommt dann bis zu zwei weitere desselben Absenders, die ähnlich
aussehen, und der Parser muss alle lesen.

Liest ein Parser diese, wird er an den anderen Dokumenten des Bereichs ausprobiert, zu denen er passt. Liest er eines davon nicht, bekommt das
Sprachmodell auch dieses und macht weiter. Bis zu drei kommen so hinzu. Jedes macht die nächsten Versuche teurer, deshalb sagt die Seite, wie viele
Dokumente gezeigt wurden. Bringen zwei Versuche hintereinander für ein solches Dokument nichts Neues, wird es aufgegeben, und Dokumente mit demselben
Problem werden gar nicht erst gezeigt. Wird es dadurch nicht besser, bekommen Sie den Parser, der die meisten Dokumente liest; der letzte Eintrag sagt, von welchem Versuch er ist. Das Sprachmodell kann auch
feststellen, dass ein solches Dokument etwas anderes ist, etwa eine Stornierung. Dann passt der Parser nicht dazu, und Sie finden es mit
diesem Hinweis unter *Andere Dokumente des Bereichs*.

Wird die Anwendung mittendrin neu gestartet, beginnt die Arbeit einmal von vorn. Passiert das ein zweites Mal, endet sie, und Sie können den Parser erneut anfordern.

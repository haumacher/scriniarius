---
description: Die Seite Parser - welche Dokumente von Banken gelesen werden können, einen vom Sprachmodell geschriebenen Parser prüfen und freigeben, neu schreiben lassen, abschalten, neue Arten von Dokumenten.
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
Parser. Ob die richtigen Wörter an der richtigen Stelle stehen, sehen nur Sie.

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
   zum Teil gedruckt ist. Die Beträge werden ohne sie genauso gebucht. Fehlt das Konto oder das Depot, zählt das des Dossiers, in dem das
   Dokument liegt. Brauchen Sie eine davon, sagen Sie bei *Neu schreiben*, wo sie steht.
5. Drücken Sie *Freigeben*.

Fehlt etwas, das zum Buchen nötig ist, sagt die Seite, was, und der Parser lässt sich nicht freigeben. Das gilt auch für Parser, die eine frühere
Version geschrieben hat und die noch warten. Was schon freigegeben ist, bleibt in Verwendung.

Druckt ein Dokument ein weiteres Wertpapier, eine weitere Abrechnung oder einen weiteren Umsatz, den der Parser nicht gelesen hat, wird nichts daraus gebucht. Ist es das
Dokument, für das der Parser geschrieben wurde, wird er nicht zur Freigabe angeboten. Das kann auch ein Dokument treffen, das ein zweites
Wertpapier nur nennt, wenn es außerhalb des Fließtexts steht. Lassen Sie den Parser dann neu schreiben, und sagen Sie dazu, was es mit dem anderen Wertpapier
auf sich hat.

Jedes Dokument muss selbst sagen, was es ist. Passt ein Parser für Käufe zu einem Verkauf oder zu einer Stornierung, wird nichts daraus gebucht. Das gilt
auch, wenn ein Betrag mit einem Minus gedruckt ist, das dort nicht hingehört, wenn die Abrechnungen eines Dokuments zu mehreren Depots oder Konten
gehören und wenn die Umsätze eines Kontos in einer anderen Währung als EUR sind.

Von da an gilt der Parser in allen [Bereichen](doc:areas). Die Dokumente, denen ein Parser fehlt, werden von selbst erneut gelesen und gebucht,
wenn er passt.

Administratoren haben Zugriff auf alle Bereiche. Bei der Freigabe sehen sie deshalb auch das Dokument, für das der Parser geschrieben wurde.

## Neu schreiben lassen

Stimmt etwas nicht, drücken Sie *Neu schreiben* und sagen Sie, was: *Der Empfänger steht in der zweiten Zeile.* Auch der neue Parser wartet auf
seine Freigabe. Ist der bisherige in Verwendung, bleibt er es bis dahin. Von Hand lässt sich ein Skript nicht ändern.

## Abschalten und löschen

*Abschalten* beendet die Verwendung eines Parsers. Was gebucht ist, bleibt. Sie können ihn wieder freigeben. *Löschen* entfernt ihn endgültig.

## Einen Parser der Anwendung ersetzen

Öffnen Sie ein Dokument, das er falsch liest, und wählen Sie im Menü *Mehr* den Befehl *Parser schreiben lassen*. Das können nur
Administratoren. Geben Sie den neuen Parser hier frei, hat er Vorrang vor dem der Anwendung. Das Dokument wird erneut gelesen, ebenso die
derselben Form, die noch nicht gebucht sind. Was gebucht ist, bleibt.

Gehen bei einem Dokument die Prüfungen des einen Parsers nicht auf, die des anderen aber schon, wird der andere verwendet.

Auch eine neue Version von Scriniarius kann einen Parser für dieselben Dokumente mitbringen. Der freigegebene bleibt in Verwendung. Wählen Sie ihn
aus, sehen Sie einen Hinweis auf den der Anwendung. Um diesen zu verwenden, schalten Sie den freigegebenen ab.

## Art freigeben

Sie geben einen Parser für die Art von Dokument frei, die Sie gesehen haben, etwa Auszüge eines Kontos. Liest er später eine andere, etwa eine
Abrechnung, oder kommt in einem Export ohne Salden zum ersten Mal Geld herein, wird nichts gebucht. Das Dokument steht unter
[Offene Punkte](doc:open-items#auszug-nicht-gebucht), und nur Administratoren finden dort *Art freigeben*.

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

Es hilft, wenn der Absender der Dokumente eingetragen ist: Das Sprachmodell bekommt dann bis zu zwei weitere desselben Absenders, die ähnlich
aussehen, und der Parser muss alle lesen.

Liest ein Parser diese, wird er an den anderen Dokumenten des Bereichs ausprobiert, zu denen er passt. Liest er eines davon nicht, bekommt das
Sprachmodell auch dieses und macht weiter. Bis zu drei kommen so hinzu. Jedes macht die nächsten Versuche teurer, deshalb sagt die Seite, wie viele
Dokumente gezeigt wurden. Bringen zwei Versuche hintereinander für ein solches Dokument nichts Neues, wird es aufgegeben, und Dokumente mit demselben
Problem werden gar nicht erst gezeigt. Wird es dadurch nicht besser, bekommen Sie den Parser, der die meisten Dokumente liest; der letzte Eintrag sagt, von welchem Versuch er ist. Das Sprachmodell kann auch
feststellen, dass ein solches Dokument etwas anderes ist, etwa eine Stornierung. Dann passt der Parser nicht dazu, und Sie finden es mit
diesem Hinweis unter *Andere Dokumente des Bereichs*.

Wird die Anwendung mittendrin neu gestartet, beginnt die Arbeit einmal von vorn. Passiert das ein zweites Mal, endet sie, und Sie können den Parser erneut anfordern.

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

Die Anwendung hat den Parser schon geprüft: Die Zahlungen ergeben die Salden des Dokuments, und nichts aus dem Dokument steht im Parser. Ob die
richtigen Wörter an der richtigen Stelle stehen, sehen nur Sie.

1. Wählen Sie den Parser aus. Unter seinem Zustand steht, was er in dem Dokument liest, für das er geschrieben wurde.
2. Öffnen Sie das Dokument bei *Geschrieben für* und vergleichen Sie den Zeitraum, die Salden und die Zahlungen mit ihren Vorzeichen.
3. Drücken Sie *Freigeben*.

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
- **Kein Parser besteht die Prüfungen:** Versuchen Sie es erneut oder nehmen Sie ein stärkeres Sprachmodell.

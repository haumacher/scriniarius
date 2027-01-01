---
description: Auszüge und Umsatzexporte einer Bank - was gelesen wird, der erste Auszug eines Kontos, ein fehlender Auszug, dasselbe zweimal, Überträge zwischen eigenen Konten, Auszüge löschen und verschieben.
order: 46
---

# Auszüge der Bank

Fügen Sie die Kontoauszüge Ihrer Bank hinzu wie jedes andere Dokument. Was darauf steht, erscheint als Zahlungen auf dem
[Konto](doc:accounts), ohne dass Sie etwas abtippen.

## Was gelesen wird

- Kontoauszüge als PDF-Datei, wie die Bank sie bereitstellt. Ein gescannter Auszug wird nicht gebucht.
- Umsätze, die Sie bei der Bank im Format CAMT exportiert haben, siehe [Umsätze im Format CAMT](#umsätze-im-format-camt). Das geht bei
  jeder Bank, die es anbietet, etwa bei den Sparkassen.
- Umsätze, die Sie bei der ING oder bei PayPal als CSV-Datei exportiert haben.
- Abrechnungen von Wertpapieren. Siehe [Depot](doc:portfolio).
- Die jährliche Entgeltaufstellung eines Kontos. Sie kommt in die Akte des Kontos, gebucht wird nichts: Die Entgelte stehen schon in den
  Auszügen.

Scriniarius kennt noch nicht jede Bank. Einen Auszug, den es nicht kennt, liest das Sprachmodell wie jedes andere Dokument, und seine
Zahlungen werden nicht gebucht. Er steht dann unter [Offene Punkte](doc:open-items#kein-parser). Dort können Sie einen Parser
schreiben lassen: Danach kennt Scriniarius die Auszüge dieser Bank. Für ein einzelnes Dokument oder einen Scan lassen
Sie stattdessen das [Formular ausfüllen](doc:open-items#formular-bestätigen). Oder Sie exportieren die Umsätze dort im Format CAMT.

Für bekannte Auszüge braucht Scriniarius kein Sprachmodell. Es prüft, ob die Beträge zu den Salden des Auszugs passen. Passen sie nicht,
wird nichts gebucht. Am Dokument und unter [Offene Punkte](doc:open-items#dokument-nicht-gebucht) steht, warum.

Was gelesen wurde, steht am Dokument unter *Angaben der Bank*, ob es gebucht ist oder nicht: Öffnen Sie *Zeilen des Auszugs*, und Sie sehen jede Zeile
mit Tag, Gegenseite, Verwendungszweck und Betrag. *Zahlung* führt zu der Zahlung, in der sie gebucht ist, und bleibt leer, solange es keine gibt. Stimmt
etwas nicht, vergleichen Sie die Zeilen mit der Datei. Ändern lassen sie sich nicht, denn sie sind das, was die Bank angibt.

## Umsätze im Format CAMT

CAMT ist ein Format für Umsätze, das bei allen Banken gleich ist. Scriniarius liest es, ohne die Bank zu kennen.

1. Öffnen Sie im Online-Banking die Umsätze des Kontos, wählen Sie den Zeitraum und exportieren Sie sie. Bietet die Bank mehrere Formate an,
   nehmen Sie eines, das CAMT heißt und eine XML- oder ZIP-Datei ergibt, zum Beispiel *CAMT V8* oder *CAMT.052*. *CSV-CAMT* und *MT940* sind
   andere Formate, die Scriniarius nicht liest.
2. Fügen Sie die Datei hinzu, wie sie ist. Eine ZIP-Datei brauchen Sie nicht zu entpacken.

- Vorgemerkte Umsätze werden nicht gebucht. Sie kommen mit einem späteren Export.
- Ein Zeitraum darf sich mit einem anderen Export oder mit Auszügen in PDF überschneiden: Was schon gebucht ist, wird nicht noch einmal gebucht.
- Exportieren Sie jedes Konto für sich. Eine Datei mit mehreren Konten wird nicht gebucht.
- Für diese Dateien gibt es keine Vorschau. Was darin steht, sehen Sie an den Zahlungen des Kontos.

## Der erste Auszug eines Kontos

Der erste Auszug wartet im [Eingang](doc:filing), denn es gibt noch kein Konto mit seiner IBAN.

1. Wählen Sie den Auszug aus und drücken Sie *Neue Akte*. Name, Konto, Währung und IBAN sind schon ausgefüllt.
2. Berichtigen Sie den Namen, wenn Sie möchten, und drücken Sie *Anlegen*.

Die Zahlungen sind dann gebucht, und die Akte beginnt mit dem *Anfangssaldo*. Alle Auszüge desselben Kontos, die im Eingang warten,
kommen mit. Jeder spätere findet sein Konto von selbst.

Haben Sie schon eine Akte mit Konto, ordnen Sie ihr den Auszug zu. Hat das Konto noch keine IBAN, bietet der Dialog an, die des Auszugs
einzutragen. Sie steht auch in der Akte: *Akte bearbeiten* im Menü *Mehr*.

Eine Datei von PayPal nennt kein Konto. Sie gehört zum Konto der Akte, in der sie liegt. Wählen Sie bei *Neue Akte* den Korrespondenten als
Kennzeichen, dann kommt auch die nächste dorthin.

Ein älterer Auszug darf später kommen: Der Anfangssaldo rückt dann zurück, der heutige Saldo bleibt.

## Es fehlt ein Auszug

Folgt auf Januar der März, zeigt die Liste der Zahlungen eine rote Zeile *Auszug fehlt* mit den fehlenden Tagen und dem Betrag, um den sich der
Saldo in dieser Zeit geändert hat. Fügen Sie den Auszug hinzu, dann verschwindet die Zeile.

*Weicht vom Auszug ab* heißt: Es fehlt kein Tag, aber die Zahlungen ergeben nicht den Saldo des Auszugs. Oft ist eine Zahlung von Hand
eingetragen, die nicht auf dem Auszug steht.

Diese Zeilen und der Anfangssaldo sind berechnet. Sie lassen sich nicht zuordnen, ziehen oder löschen.

## Dasselbe zweimal

Fügen Sie ruhig alles hinzu, was Sie haben. Eine Zahlung, die im Auszug und in einem Export steht, wird einmal gebucht, und eine, die Sie von
Hand eingetragen haben, wird wiedererkannt. Kommen mehrere infrage, fragt Scriniarius Sie unter [Offene Punkte](doc:open-items#mögliches-doppel). An der Zahlung stehen unter *Angegeben in* alle Dokumente dazu.

Datum, Empfänger und Verwendungszweck einer Zahlung können Sie ändern. Ihr Betrag ist der des Auszugs und bleibt. Darunter steht unverändert,
was die Bank angibt.

## Überträge zwischen eigenen Konten

Überweisen Sie vom Girokonto auf das Sparkonto, steht der Betrag auf den Auszügen beider Konten. Nennt einer der Auszüge die IBAN des anderen
Kontos, wird daraus von selbst eine Zahlung. Sonst sind es zuerst zwei offene Zahlungen. Ordnen Sie eine von ihnen dem anderen Konto zu, dann
werden sie zu einer.

## Einen Auszug löschen

Die Zahlungen, die nur in diesem Auszug stehen, werden mit gelöscht. Vorher sehen Sie, wie viele es sind. Was auch in einem anderen Dokument steht
oder von Hand eingetragen ist, bleibt. [Stellen](doc:documents#wiederherstellen) Sie den Auszug wieder her, wird er neu gebucht; welchen Konten Sie seine Zahlungen
zugeordnet hatten, ist aber verloren.

Im [Dateimanager](doc:file-manager) lässt sich ein gebuchter Auszug nicht löschen, denn er kann Sie nicht fragen.

## Einen Auszug in einen anderen Bereich verschieben

Seine Zahlungen werden hier gelöscht und im anderen [Bereich](doc:areas) neu gebucht, sobald dort ein Konto seine IBAN hat. Ihre
Zuordnungen gehen verloren. Der Dialog sagt, wie viele Zahlungen das betrifft.

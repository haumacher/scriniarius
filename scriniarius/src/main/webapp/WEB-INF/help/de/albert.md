---
description: Der Assistent Albert - was Sie fragen können, welche Dokumente er sieht, einen Parser korrigieren und was er nur mit Ihrer Zustimmung tut.
order: 100
---

# Albert

Albert ist ein Assistent, der Fragen zu Ihren Dokumenten beantwortet. Der Knopf unten rechts öffnet ihn über jeder Seite und schließt
ihn wieder.

## Fragen stellen

Schreiben Sie, wie Sie einen Menschen fragen würden, und drücken Sie die Eingabetaste:

- „Wann kann ich das kündigen?“, wenn ein Vertrag ausgewählt ist
- „Was haben wir letztes Jahr für Strom bezahlt?“
- „Welche Rechnungen sind noch nicht bezahlt?“
- „Welche Versicherungen laufen nächstes Jahr ab?“

Albert erfährt, was Sie geöffnet haben: das ausgewählte Dokument, sonst die ausgewählte Akte, den Korrespondenten, das Schlagwort
oder den Scanner. Ist nichts ausgewählt, ist es der [Bereich](doc:areas). Wählen Sie ein anderes Dokument aus, gilt Ihre nächste
Frage diesem. Auf den Seiten *Korrespondenten* und *Schlagwörter* öffnen Sie das Dokument dafür. Mehrere ausgewählte Dokumente erfährt Albert nicht: Nennen Sie in der Frage, welche Sie meinen.

Das Gespräch geht weiter, wenn Sie die Seite wechseln oder Albert schließen. Mit *Neuer Chat* beginnen Sie ein anderes. Frühere
Gespräche stehen unter *Chats*. Andere Benutzer sehen Ihre Chats nicht.

Albert kann sich irren. Sehen Sie im Dokument nach, wenn es darauf ankommt.

## Was Albert sieht

Albert sieht, worauf Sie Zugriff haben, in allen Ihren Bereichen, und sonst nichts. Was Sie geöffnet haben, ist nur ein Hinweis.

## Was Albert ändert

Albert kann auch etwas für Sie ändern, zum Beispiel: „Lege diese drei Rechnungen in die Akte Steuern / 2026“ oder
„Diese Rechnung habe ich bar bezahlt“. Er zeigt Ihnen, was er tun will, und wartet auf Ihre Zustimmung, solange der Schalter *Automatisch freigeben* unter dem Text ausgeschaltet ist.

## Einen Brief schreiben

Wählen Sie zum Beispiel einen Vertrag aus und schreiben Sie: „Schreibe eine Kündigung für diesen Vertrag.“ Albert übernimmt Empfänger,
Anschrift und Vertragsnummer aus dem Dokument und sagt, was fehlt. Kennt er Ihre eigene Anschrift nicht, fragt er danach. Für den
nächsten Brief merkt er sie sich nur, wenn Sie zustimmen.

Der Brief erscheint neben dem Chat. Dort können Sie ihn bearbeiten und herunterladen, zum Beispiel als PDF, oder Sie sagen Albert, was
er ändern soll. Albert verschickt ihn nicht. Auf Wunsch („Lege den Brief ins Archiv“) legt er ihn als PDF in die Akten des Vertrags,
sobald Sie zustimmen.

Lesen Sie den Brief, bevor Sie ihn verschicken. Prüfen Sie bei einer Kündigung die Kündigungsfrist und die verlangte Form im Vertrag:
Albert gibt keinen Rechtsrat.

## Einen Parser korrigieren

Hat ein [vom Sprachmodell geschriebener Parser](doc:admin/documents/parsers) in einem Dokument einer Bank einen Wert falsch gelesen, öffnen Sie das Dokument und sagen Sie es: „Der
Zahltag ist falsch, korrigiere das.“ Albert sucht die richtige Stelle im Dokument, probiert sie an diesem und an anderen Dokumenten des Parsers aus und
sagt Ihnen, was sich ändern würde. Sobald Sie zustimmen, speichert er den korrigierten Parser.

Verwendet wird er dann noch nicht: Ein Administrator muss ihn freigeben, das übernimmt Albert nicht. Nach der Freigabe ändern sich Texte und Tage von
selbst, außer was jemand von Hand geändert hat. Ist ein Betrag oder ein Konto ein anderes, werden Sie [gefragt](doc:open-items#dokument-anders-gelesen), bevor etwas neu gebucht wird. Albert berichtet nur von Dokumenten, auf die Sie Zugriff haben; was aus allen anderen wird, sieht der Administrator vor der Freigabe. Sie brauchen das Recht, das Dokument zu ändern. Parser, die zur Anwendung gehören, lassen sich nicht korrigieren.

## Einen anderen Assistenten verwenden

Auch ein Assistent auf Ihrem Rechner, etwa Claude Code, kann mit Ihren Dokumenten arbeiten:

1. Öffnen Sie oben rechts das Menü mit Ihrem Namen, dann *Einstellungen* und dort *Verbundene Anwendungen*.
2. Drücken Sie *Assistenten verbinden* und wählen Sie, was er darf. Mit *Nur lesen* beantwortet er Fragen. Mit *Lesen und ändern*
   kann er auch Dokumente hinzufügen und ablegen.
3. Drücken Sie *Verbinden*, kopieren Sie den angezeigten Befehl und führen Sie ihn auf Ihrem Rechner aus. Er wird nur dieses eine
   Mal angezeigt.

Der Befehl enthält ein Zugriffstoken, das wie ein Passwort wirkt: Geben Sie es nicht weiter. Um den Assistenten zu trennen, wählen
Sie seinen Eintrag in derselben Liste aus und drücken Sie *Widerrufen*.

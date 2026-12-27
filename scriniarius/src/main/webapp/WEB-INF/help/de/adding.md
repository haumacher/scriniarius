---
description: Dokumente scannen und hochladen, Word-, Excel- und Textdateien, elektronische Rechnungen, einen Stapel als ein Dokument oder jedes Blatt einzeln, eine Seite nachreichen und direkt in eine Akte hinzufügen.
order: 10
---

# Dokumente hinzufügen

Dokumente fügen Sie auf den Seiten *Eingang* und *Akten* hinzu. Jedes neue Dokument wird von selbst gelesen und
[abgelegt](doc:filing), während Sie weiterarbeiten.

## Hochladen

Drücken Sie *Hochladen* und wählen Sie eine oder mehrere Dateien. Aus jeder Datei wird ein Dokument. Diese Dateien werden
angenommen:

- PDF-Dateien und Bilder
- Dateien von Word, Excel und PowerPoint: `.docx`, `.xlsx`, `.pptx`
- Dateien von LibreOffice: `.odt`, `.ods`, `.odp`
- Textdateien: `.txt`
- elektronische Rechnungen (XRechnung): `.xml`

Eine Datei, die es schon gibt, wird kein zweites Mal aufgenommen. Eine Meldung nennt das Dokument, zu dem sie gehört.

### Office- und Textdateien

Aus einer Office- oder Textdatei wird vor dem Lesen eine PDF-Datei gemacht. Diese sehen Sie in der *Vorschau*, und die Suche
findet sie wie jedes andere Dokument. Das Original bleibt unverändert erhalten, siehe
[Die Originaldatei](doc:documents#die-originaldatei).

- Makros werden nicht ausgeführt, und Bilder und Tabellen, die in der Datei nur verknüpft sind, fehlen in der PDF-Datei.
- Lässt sich keine PDF-Datei machen, steht der Grund am Dokument. Eine Datei mit Passwort zum Beispiel speichern Sie ohne
  Passwort und fügen sie erneut hinzu.
- Sagt eine Meldung, dass auf dem Server LibreOffice fehlt, fragen Sie Ihren Administrator.

### Elektronische Rechnungen

Eine elektronische Rechnung bringt ihre Werte als Daten mit. Datum, Betrag, Fälligkeit, Absender, Rechnungsnummer und Kundennummer
werden von dort übernommen, siehe
[Werte einer elektronischen Rechnung](doc:filing#werte-einer-elektronischen-rechnung).

- **ZUGFeRD und Factur-X** sind PDF-Dateien, in denen die Daten stecken. Fügen Sie sie hinzu wie jede andere PDF-Datei.
- **Eine XRechnung** ist eine Datei mit der Endung `.xml`, die so niemand lesen kann. Aus ihr wird eine lesbare PDF-Datei gemacht,
  mit den Positionen, den Steuern und den Angaben zur Zahlung. Die XML-Datei bleibt unverändert erhalten, siehe
  [Die Originaldatei](doc:documents#die-originaldatei). Sie ist die Rechnung, die PDF-Datei ist nur eine Ansicht davon.
- Andere XML-Dateien werden nicht angenommen. Ist eine elektronische Rechnung beschädigt, steht das am Dokument; bitten Sie dann den
  Absender, sie noch einmal zu schicken.

## Scannen

Legen Sie das Papier in den Scanner und drücken Sie *Scannen*. Was in einem Zug gescannt wird, wird **ein** Dokument. Nimmt der
Scanner das Papier aus dem Einzug, ist das der ganze Stapel.

Gibt es mehrere Scanner, werden Sie beim ersten Mal nach Ihrem gefragt. Wählen Sie ihn aus und drücken Sie dann noch einmal
*Scannen*. Die Anwendung merkt sich die Wahl; mit *Scanner wählen* im Menü *Mehr* ändern Sie sie. Wie ein Scanner in die Liste
kommt, steht unter [Scanner](doc:scanners).

### Mehrere Papiere auf einmal

Haben Sie einen Stapel einzelner Papiere von je einem Blatt, wählen Sie im Menü *Mehr* den Befehl *Jedes Blatt als Dokument
scannen*. Jedes Blatt wird ein eigenes Dokument. Den Befehl gibt es nur, wenn Ihr Scanner das Papier aus dem Einzug nimmt.

## Eine Seite nachreichen

Fehlt in einem Dokument eine Seite? Legen Sie sie in den Scanner, wählen Sie das Dokument aus und drücken Sie *Seite
hinzufügen*. Die Seite kommt ans Ende, und das Dokument wird neu gelesen. Ob das Dokument gescannt oder hochgeladen wurde,
spielt keine Rolle; aus einem Bild wird dabei eine PDF-Datei.

Sind die Seiten vertauscht oder stehen sie auf dem Kopf, oder sind mehrere Schreiben in einem Dokument gelandet, hilft
[Seiten bearbeiten](doc:documents#seiten-bearbeiten).

## Direkt in eine Akte

Ist auf der Seite *Akten* eine Akte ausgewählt, kommt alles, was Sie scannen oder hochladen, in diese Akte. Auch dort wird es
gelesen und beschrieben, bleibt aber, wo Sie es hingelegt haben: Die Ablage fügt keine weitere Akte hinzu.

Auf der Seite *Eingang* sucht die Ablage eine Akte mit passendem [Kennzeichen](doc:dossiers#kennzeichen).

## Andere Wege

- Mit dem Handy oder einem Scanner an einem anderen Rechner: [die App ScanMe](doc:scanme).
- Durch Kopieren von Dateien auf Ihrem Rechner: [der Dateimanager](doc:file-manager).
- Mit einem Knopfdruck am Scanner: Fragen Sie Ihren Administrator. Die Scans kommen dann von selbst im Eingang an.
- Durch Verschieben einer E-Mail in einen Ordner Ihres Postfachs: Fragen Sie Ihren Administrator. Die Anhänge der E-Mail, etwa eine
  Rechnung, kommen dann von selbst im Eingang an.

---
description: Dokumente scannen und hochladen, Word-, Excel- und Textdateien, elektronische Rechnungen, jede andere Datei, das Datum im Dateinamen, einen Stapel als ein Dokument oder jedes Blatt einzeln, eine Seite nachreichen und direkt in eine Akte hinzufügen.
order: 10
---

# Dokumente hinzufügen

Dokumente fügen Sie auf den Seiten *Eingang* und *Akten* hinzu. Jedes neue Dokument wird von selbst gelesen und
[abgelegt](doc:filing), während Sie weiterarbeiten. *Gerade hinzugefügt* im Eingang zeigt,
[in welche Akten die neuen Dokumente gekommen sind](doc:filing#wo-die-neuen-dokumente-sind).

## Das erste Dokument

Solange in einem [Bereich](doc:areas) keine Dokumente liegen, sagt der *Eingang*, wie Sie anfangen, und bietet die Wege dafür als
Schaltflächen an:

- *Scannen*, wenn ein [Scanner](doc:scanners) eingerichtet ist. Sie wählen den Scanner, und er beginnt.
- *Hochladen*, für Dateien auf diesem Gerät.
- *Handy verbinden*, um vom Handy aus zu scannen, siehe [ScanMe verbinden](doc:scanme).

Mit dem ersten Dokument, wie auch immer es ankommt, tritt die Liste der Dokumente an diese Stelle.

**Ist kein Sprachmodell eingerichtet,** sagt es der Eingang dort. Dokumente werden dann aufbewahrt, aber weder beschrieben noch abgelegt.
Sind Sie Administrator, führt *Sprachmodell einrichten* zur Seite *Geheimnisse* der Administration, wo Sie den Schlüssel eintragen.
Sonst wenden Sie sich an Ihren Administrator. Schon hinzugefügte Dokumente werden gelesen, sobald der Schlüssel da ist.

## Hochladen

Drücken Sie *Hochladen* und wählen Sie eine oder mehrere Dateien. Aus jeder Datei wird ein Dokument. Diese Dateien werden
gelesen:

- PDF-Dateien und Bilder (JPEG, PNG, GIF, TIFF, WebP, HEIC, BMP)
- Dateien von Word, Excel und PowerPoint: `.docx`, `.xlsx`, `.pptx`
- Dateien von LibreOffice: `.odt`, `.ods`, `.odp`
- Textdateien: `.txt`
- elektronische Rechnungen (XRechnung): `.xml`

Auch [jede andere Datei](#andere-dateien) können Sie hinzufügen. Nicht angenommen werden leere Dateien und was Programme nur
vorübergehend anlegen: Dateien mit der Endung `.tmp`, `.part` oder `.crdownload` und solche, deren Name mit einem Punkt oder `~`
beginnt.

Eine Datei, die es schon gibt, wird kein zweites Mal aufgenommen. Eine Meldung nennt das Dokument, zu dem sie gehört.

### Andere Dateien

Eine Zeichnung, eine ZIP-Datei, ein Video, die Datei eines Steuerprogramms: Was zu einer Sache gehört, kann in ihre Akte. Scriniarius
kann eine solche Datei nicht lesen und bewahrt sie unverändert auf.

- Der Titel ist der Dateiname. Datum, Korrespondent, Schlagwörter und alles andere tragen Sie mit *Bearbeiten* selbst ein. Die Suche
  findet das Dokument darüber.
- In einer Akte ist es gleich abgelegt. Im Eingang wartet es auf Sie: Drücken Sie *Akte zuordnen*.
- Es gibt keine Vorschau. Mit *Herunterladen* bekommen Sie die Datei.
- Das Sprachmodell bekommt von der Datei nichts, auch nicht ihren Namen.

Auch eine Datei, die nicht das ist, was ihr Name sagt, wird so aufbewahrt, etwa eine `.pdf`, die keine PDF-Datei ist.

### Ein Datum im Dateinamen

Beginnt der Name einer Datei mit einem Datum wie `2026-12-24`, wird es das Datum des Dokuments, und der Rest wird der Titel: Aus
`2026-12-24 Lageplan.dwg` wird *Lageplan* vom 24.12.2026. Das gilt für jede Datei. Steht in einem Dokument, das gelesen wird, ein
anderes Datum, gilt dieses.

### Office- und Textdateien

Aus einer Office- oder Textdatei wird vor dem Lesen eine PDF-Datei gemacht. Diese sehen Sie in der *Vorschau*, und die Suche
findet sie wie jedes andere Dokument. Das Original bleibt unverändert erhalten, siehe
[Die Originaldatei](doc:documents#die-originaldatei).

- Makros werden nicht ausgeführt, und Bilder und Tabellen, die in der Datei nur verknüpft sind, fehlen in der PDF-Datei.
- Lässt sich keine PDF-Datei machen, steht der Grund am Dokument. Eine Datei mit Passwort zum Beispiel speichern Sie ohne
  Passwort und fügen sie erneut hinzu.
- Sagt eine Meldung im Eingang, dass Office- und Textdateien warten, fehlt auf dem Server LibreOffice oder es arbeitet gerade nicht.
  Die Dateien sind gespeichert. Dauert es länger, fragen Sie Ihren Administrator.

### Elektronische Rechnungen

Eine elektronische Rechnung bringt ihre Werte als Daten mit. Datum, Betrag, Fälligkeit, Absender, Rechnungsnummer und Kundennummer
werden von dort übernommen, siehe
[Werte einer elektronischen Rechnung](doc:filing#werte-einer-elektronischen-rechnung).

- **ZUGFeRD und Factur-X** sind PDF-Dateien, in denen die Daten stecken. Fügen Sie sie hinzu wie jede andere PDF-Datei.
- **Eine XRechnung** ist eine Datei mit der Endung `.xml`, die so niemand lesen kann. Aus ihr wird eine lesbare PDF-Datei gemacht,
  mit den Positionen, den Steuern und den Angaben zur Zahlung. Die XML-Datei bleibt unverändert erhalten, siehe
  [Die Originaldatei](doc:documents#die-originaldatei). Sie ist die Rechnung, die PDF-Datei ist nur eine Ansicht davon.
- Eine XML-Datei mit den [Umsätzen eines Kontos](doc:statements#umsätze-im-format-camt) wird gebucht. [Andere](#andere-dateien) XML-Dateien werden aufbewahrt, aber nicht gelesen. Ist eine elektronische Rechnung beschädigt, steht das am Dokument; bitten Sie dann den
  Absender, sie noch einmal zu schicken.

## Scannen

Legen Sie das Papier in den Scanner und drücken Sie *Scannen*. Was in einem Zug gescannt wird, wird **ein** Dokument. Nimmt der
Scanner das Papier aus dem Einzug, ist das der ganze Stapel.

Gibt es mehrere Scanner, drücken Sie *Scannen mit …* und doppelklicken Sie auf den gewünschten: Er scannt sofort. *Scannen*
nimmt von da an denselben, ohne zu fragen. Wie ein Scanner in die Liste kommt, steht unter [Scanner](doc:scanners).

### Mehrere Papiere auf einmal

Für Stapel einzelner Papiere von je einem Blatt, etwa Quittungen, richten Sie einen eigenen Scanner ein:
[Duplizieren](doc:scanners#andere-einstellungen-für-denselben-scanner) Sie Ihren und schalten Sie *Jedes Blatt ein Dokument*
ein. Wählen Sie ihn mit *Scannen mit …*, dann wird jedes Blatt ein eigenes Dokument. Einen einzelnen Stapel können Sie auch
als ein Dokument scannen und mit [Seiten bearbeiten](doc:documents#seiten-bearbeiten) trennen.

## Eine Seite nachreichen

Fehlt in einem Dokument eine Seite? Legen Sie sie in den Scanner, wählen Sie das Dokument aus und drücken Sie *Seite
hinzufügen*. Die Seite kommt ans Ende, und das Dokument wird neu gelesen. Ob das Dokument gescannt oder hochgeladen wurde,
spielt keine Rolle; aus einem Bild wird dabei eine PDF-Datei. Soll ein anderer Scanner sie einlesen, wählen Sie im Menü
*Mehr* den Befehl *Seite hinzufügen mit …*.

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

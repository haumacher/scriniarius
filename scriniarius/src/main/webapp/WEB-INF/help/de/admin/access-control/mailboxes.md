---
description: Die Seite Postfächer - Anhänge von E-Mails zu Dokumenten machen, ein Postfach einrichten, was übernommen wird und wohin die E-Mails danach kommen.
order: 23
---

# Postfächer

Viele Rechnungen kommen per E-Mail. Ist hier ein Postfach eingerichtet, genügt es, eine E-Mail in einen bestimmten Ordner des Postfachs
zu verschieben: Scriniarius übernimmt ihre Anhänge. Sie kommen im Eingang eines [Bereichs](doc:areas) an und werden dort
gelesen und abgelegt.

## Ein Postfach einrichten

1. Legen Sie in Ihrem Mailprogramm einen Ordner dafür an, etwa `Rechnungen`. Was Sie dorthin verschieben, wird übernommen.
2. Drücken Sie *Neues Postfach*. Geben Sie einen Namen ein und wählen Sie den *Bereich*, in den die Dokumente kommen sollen.
3. Geben Sie *Server (IMAP)*, *Verschlüsselung*, *Port* und *Anmeldename* ein, wie Ihr Mail-Anbieter sie angibt.
4. Geben Sie das *Passwort* ein. **Es öffnet das ganze Postfach.** Bietet Ihr Anbieter App-Passwörter an, legen Sie eines für
   Scriniarius an: Sie können es dort jederzeit widerrufen, ohne Ihr eigenes Passwort zu ändern.
5. Drücken Sie *Verbindung testen*. Gelingt die Anmeldung, bietet *Ordner* die Ordner des Postfachs an. Wählen Sie Ihren aus. Sie können
   auch den Posteingang selbst wählen; dann wird jede eingehende E-Mail übernommen.
6. Wählen Sie unter *Übernommene Dateien*, [welche Anhänge](#übernommene-dateien) Dokumente werden.
7. Drücken Sie *Speichern*.

Für einen weiteren Ordner desselben Postfachs, etwa einen für die Firma mit eigenem Bereich, legen Sie einen weiteren Eintrag mit demselben
Anmeldenamen an. Denselben Ordner können Sie nicht zweimal wählen.

Das Passwort wird verschlüsselt gespeichert und nie wieder angezeigt. Um es zu ersetzen, drücken Sie *Bearbeiten* und geben Sie das neue
ein. Ändern Sie den Server oder den Anmeldenamen, müssen Sie auch das Passwort erneut eingeben.

**Microsoft 365 und Outlook.com** lassen Programme nicht mehr mit einem Passwort zu. Richten Sie dort eine Regel ein, die die
betreffenden E-Mails an ein Postfach bei einem anderen Anbieter weiterleitet, und tragen Sie dieses hier ein.

## Was mit den E-Mails geschieht

Alle paar Minuten sieht Scriniarius in dem Ordner nach; *Jetzt abrufen* tut es sofort. Die Dateien, die an einer E-Mail
hängen, werden Dokumente, auch die einer E-Mail, die an einer anderen hängt. Übernommen werden nur Dateien der
[gewählten Arten](#übernommene-dateien). Bilder, die zum Text gehören, etwa das Logo in einer Signatur, bleiben immer weg. Eine Datei, die der Bereich schon hat, wird kein zweites Mal aufgenommen.

Danach kommt die E-Mail in einen Unterordner, den Scriniarius anlegt:

- *Verarbeitet*: Mindestens ein Anhang wurde übernommen oder war schon da.
- *Nicht übernommen*: Es gab keinen Anhang, der sich übernehmen ließ. Sehen Sie sich diese E-Mails selbst an; vielleicht steht die
  Rechnung im Text der E-Mail, hinter einem Link, oder der Anhang ist von einer Art, die nicht gewählt ist.

Gelöscht wird keine E-Mail. Soll eine E-Mail noch einmal verarbeitet werden, verschieben Sie sie zurück. E-Mails in anderen Ordnern bleiben
unberührt. Die Unterordner heißen in der Sprache, die Sie beim Anlegen des Eintrags benutzen.

Wer die E-Mail geschickt hat, spielt keine Rolle. Die Dokumente sieht nur, wer Zugriff auf den Bereich hat.

## Übernommene Dateien

Für jedes Postfach wählen Sie, welche Anhänge übernommen werden, mindestens eine Art:

- *PDF-Dateien*
- *Bilder*: JPEG, PNG, GIF, TIFF, WebP, HEIC und BMP
- *Office- und Textdateien*, auch elektronische Rechnungen (XRechnung)
- *Andere Dateien*: alles Übrige, etwa Termine (`.ics`), ZIP-Dateien und Zeichnungen. Sie werden
  [aufbewahrt, aber nicht gelesen](doc:adding#andere-dateien).

Anfangs sind die ersten drei gewählt. *Andere Dateien* lohnen sich für einen Ordner, in den Sie E-Mails von Hand verschieben. Wird jede
eingehende E-Mail übernommen, kommt damit auch vieles an, was niemand braucht.

Um das zu ändern, drücken Sie *Bearbeiten*. Es gilt für die E-Mails, die danach verarbeitet werden.

## Wenn etwas nicht klappt

*Zuletzt abgerufen* sagt, wann Scriniarius zuletzt in den Ordner gesehen hat, und *Letzter Fehler*, warum das gescheitert oder eine
E-Mail liegen geblieben ist. Die E-Mails bleiben im Ordner, und Scriniarius versucht es erneut, nach mehreren Fehlern seltener.
Haben Sie die Ursache behoben, drücken Sie *Jetzt abrufen*.

Steht unter *Letzter Fehler*, dass das gespeicherte Passwort nicht lesbar ist, zum Beispiel nach einem Umzug der Installation ohne ihre
Secrets, geben Sie das Passwort erneut ein.

## Ein Postfach löschen

Wählen Sie den Eintrag aus und drücken Sie *Löschen*. Das Passwort wird mit gelöscht. Die E-Mails bleiben bei Ihrem Anbieter, die Dokumente
hier. Haben Sie den Eintrag gelöscht, weil das Passwort bekannt geworden ist, ändern Sie es auch beim Anbieter.

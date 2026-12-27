---
description: Die Seite Scan-Zugänge - einen Scanner seine Scans selbst über SFTP senden lassen, was am Scanner einzugeben ist und einen Zugang löschen.
order: 22
---

# Scan-Zugänge

Viele Bürogeräte können einen Scan auf Knopfdruck auf einem SFTP-Server speichern. Mit einem Scan-Zugang sendet ein solcher Scanner seine
Scans an Scriniarius. Sie kommen im Eingang eines [Bereichs](doc:areas) an und werden dort abgelegt. Die Seite gibt es nur, wenn für die
Installation ein Port dafür eingestellt ist.

## Einen Scanner einrichten

1. Drücken Sie *Neuer Zugang*. Geben Sie einen Namen ein, etwa `scan-familie`. Mit ihm meldet sich der Scanner an; später lässt er
   sich nicht mehr ändern.
2. Wählen Sie den *Bereich*, in den die Scans kommen sollen.
3. Wählen Sie unter *Anmeldung mit* die Möglichkeit *Passwort*. Hat Ihr Scanner einen eigenen Schlüssel, wählen Sie *Öffentlicher
   Schlüssel* und fügen Sie den öffentlichen Schlüssel des Scanners ein.
4. Drücken Sie *Anlegen*. Bei *Passwort* zeigt ein Dialog, was am Scanner einzugeben ist: *Host*, *Port*, *Anmeldename* und *Passwort*.
   Kopieren Sie das Passwort jetzt: Es wird **nicht wieder angezeigt**.
5. Geben Sie dies am Scanner als Ziel seiner Scans ein. Der Ordner ist beliebig. Als Dateityp wählen Sie PDF.

Hat der Scanner mehrere Knöpfe, legen Sie für jeden Bereich einen Zugang an: ein Knopf für die Familie, einer für die Firma.

Alles außer dem Passwort können Sie hier jederzeit nachlesen, wenn Sie den Zugang auswählen. Fragt der Scanner nach dem Schlüssel des
Servers, laden Sie ihn unter *Öffentliche Schlüssel des Servers* herunter. *Zuletzt benutzt* zeigt, ob der Scanner durchkommt.

## Was der Scanner darf

Er kann [Dateien](doc:adding#hochladen) hinzufügen, sonst nichts. Dokumente lesen, ändern oder löschen kann er nicht. Die Scans sieht nur, wer
Zugriff auf den Bereich hat.

## Einen Zugang löschen

Haben Sie den Scanner weggegeben oder ist das Passwort verloren, wählen Sie den Zugang aus und drücken Sie *Löschen*. Nach einer Rückfrage
kann der Scanner nichts mehr speichern. Was er gesendet hat, bleibt. Für ein neues Passwort legen Sie einen neuen Zugang an.

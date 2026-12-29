# 1 Konten und Zahlungen

Familie Muster bezahlt im Herbst 2024 einen Einkauf im Baumarkt und zwei Handwerker. Vor dem Anfang steht im
[README](../README.md), wie die Anwendung mit einer leeren Datenbank gestartet wird.

Dokumente:

- `2024-10-05-Kassenbon-Baumarkt.pdf`: 80,00 €, davon 50,00 € für eine Reparatur und 30,00 € für einen Gartenstuhl
- `2024-10-08-Rechnung-Dachdecker.pdf`: 476,00 €
- `2024-11-06-Rechnung-Heizung.pdf`: 214,20 €

„→“ heißt: Das muss danach zu sehen sein. Eine Akte mit Konto zeigt entweder ihre *Zahlungen* oder ihre *Dokumente*; die
Wahl oben über der Liste gilt auch für die nächste Akte. *Mehr* ist der Knopf mit den drei Strichen über einer Liste.

## Vorbereitung

Als `root`, unter *Administration*, *Zugriffskontrolle*:

1. *Personen*, *Neue Person*: Vorname „Anna“, Nachname „Muster“, *Login erlauben*, Benutzername `anna`, ein Passwort,
   Sprache *Deutsch*, *Erstellen*. Ebenso Petra Beispiel mit dem Benutzernamen `petra`.
2. *Bereiche*: „Archiv“ auswählen, *Bearbeiten*, *Name* „Familie Muster“, *Mitglieder* Anna, *Speichern*.
3. *Neuer Bereich*: „Verein Muster“, *Mitglieder* Anna und Petra, *Anlegen*.

Als `anna`, Seite *Akten*, oben links der Bereich „Familie Muster“:

4. *Neue Akte* (das Plus über dem Baum) „Girokonto“: *Beschreibung* „Musterbank, IBAN DE63 9990 0001 0000 0001 00“,
   *Mit Konto* und *Hat einen Saldo* ankreuzen, *Anlegen*.
5. Drei weitere Akten auf der obersten Ebene, *Teil von* leer: „Einkommen“ und „Anschaffungen“, beide *Mit Konto*,
   ohne Saldo, und „Haus“ ohne Konto.
6. Unter „Haus“ die Akte „Reparaturen“ *Mit Konto*, ohne Saldo.
   → Im Baum steht „· EUR“ hinter allen Akten außer „Haus“.
7. „Girokonto“ auswählen, *Zahlung eintragen*: *Eingenommen*, *Betrag* 2.500,00, *Datum* 30.09.2024, *Empfänger oder
   Zahler* „Muster AG“, *Verwendungszweck* „Gehalt September 2024“, *Bankkonto oder Kasse* „Girokonto“, *Wofür*
   „Einkommen“, *Eintragen*.
   → „Girokonto“: Saldo 2.500,00 EUR.
8. Oben links in den Bereich „Verein Muster“ wechseln und dort die Akte „Vereinskonto“ anlegen: *Beschreibung*
   „Musterbank, IBAN DE68 9990 0003 0000 0003 00“, *Mit Konto*, *Hat einen Saldo*. Zurück zu „Familie Muster“.

## 1.1 Eine Zahlung eintragen

1. „Reparaturen“ auswählen, *Dokumente*, *Hochladen*: `2024-10-05-Kassenbon-Baumarkt.pdf`.
   → Das Dokument ist offen, *Datum* 05.10.2024, *Akten* „Reparaturen“.
   Ohne Sprachmodell heißt es „Kassenbon-Baumarkt“, seine Ablage ist *Ausstehend*, und im *Eingang* steht „Das
   Sprachmodell antwortet nicht. Die Dokumente warten.“ Das stört die nächsten Schritte nicht.
2. „Girokonto“ auswählen, *Zahlungen*, *Zahlung eintragen*: *Ausgegeben*, 80,00, 05.10.2024, „Baumarkt Musterhof“,
   „Bon-Nr. 0815“, *Bankkonto oder Kasse* „Girokonto“, *Wofür* „Reparaturen“, *Rechnung*: der Kassenbon, *Eintragen*.
   → „Girokonto“: −80,00, Saldo 2.420,00 EUR.
   → „Reparaturen“: 80,00, Summe 80,00 EUR.

## 1.2 Die Zahlung aufteilen

1. „Girokonto“ auswählen, die Zahlung an den Baumarkt ankreuzen, *Aufteilen*.
2. Bei „Reparaturen“ den Betrag auf 50,00 ändern. → *Noch zuzuordnen: 30,00 EUR*
3. *Zeile*: Eine neue Zeile hat schon den Betrag 30,00. Als *Konto* „Anschaffungen“ wählen.
   → *Noch zuzuordnen: 0,00 EUR*
4. *Übernehmen*.
   → „Girokonto“: weiter eine Zeile mit −80,00 und Saldo 2.420,00 EUR; *Andere Konten* „Anschaffungen, Reparaturen“.
   → „Reparaturen“: 50,00, *Gesamt* „von 80,00“, Summe 50,00 EUR.
   → „Anschaffungen“: 30,00, *Gesamt* „von 80,00“, Summe 30,00 EUR.
   Auf dem Handy steht in „Reparaturen“ „50,00 (von 80,00)“.

## 1.3 Zu wenig zugeordnet

1. In „Girokonto“ dieselbe Zahlung ankreuzen, *Aufteilen*, bei „Anschaffungen“ 20,00 statt 30,00 eintragen.
   → *Noch zuzuordnen: 10,00 EUR*. *Übernehmen* ist nicht möglich; der Hinweis am Knopf sagt „10,00 sind noch
   zuzuordnen.“
2. *Abbrechen*. → Alles ist wie nach 1.2.

## 1.4 Die Aufteilung zurücknehmen

1. Noch einmal *Aufteilen*, die Zeile „Anschaffungen“ mit dem Kreuz am Ende entfernen.
   → „Reparaturen“ hat wieder 80,00, *Noch zuzuordnen: 0,00 EUR*.
2. *Übernehmen*. → Alles ist wie nach 1.1: „Reparaturen“ 80,00 EUR, „Anschaffungen“ 0,00 EUR.

## 1.5 Ein Konto unterteilen

1. „Reparaturen“, *Dokumente*: `2024-10-08-Rechnung-Dachdecker.pdf` und `2024-11-06-Rechnung-Heizung.pdf` hochladen.
   Nach der ersten führt *Dokumente* über dem Dokument zurück zur Liste.
2. In „Girokonto“, *Zahlungen*, zwei Zahlungen eintragen, beide *Ausgegeben*, *Wofür* „Reparaturen“:

   | Datum | Betrag | Empfänger | Verwendungszweck | Rechnung |
   | --- | --- | --- | --- | --- |
   | 17.10.2024 | 476,00 | Dachdeckerei Musterziegel GmbH | Rechnung D-2024-117 | die des Dachdeckers |
   | 15.11.2024 | 214,20 | Heizungsbau Musterwarm GmbH | Rechnung H-24-0563 | die der Heizung |

   → „Girokonto“: Saldo 1.729,80 EUR. „Reparaturen“: Summe 770,20 EUR.
3. Unter „Reparaturen“ die Akten „Dach“ und „Heizung“ anlegen, beide ohne den Haken *Mit Konto*.
4. „Reparaturen“, *Dokumente*: Die Rechnung des Dachdeckers ankreuzen, *Akte zuordnen*, *Akte* „Dach“, *Aus den bisherigen
   Akten herausnehmen* ankreuzen, *Zuordnen*. Ebenso die Rechnung der Heizung nach „Heizung“.
   → Beide Akten haben jetzt ein Konto („· EUR“), und die Zahlungen sind mitgegangen: „Dach“ 476,00 EUR, „Heizung“
   214,20 EUR, „Reparaturen“ 80,00 EUR. Zusammen sind es weiter 770,20 EUR.
   → „Girokonto“: weiter 1.729,80 EUR; *Andere Konten* sind jetzt „Dach“ und „Heizung“.

## 1.6 Kein Konto eines anderen Bereichs

1. In „Girokonto“ die Zahlung an den Baumarkt ankreuzen, *Konto zuordnen*, unter *Konto* nach „Verein“ suchen.
   → *Nichts gefunden*. Angeboten werden nur die Konten der Familie. *Abbrechen*.
2. Als `root`, *Administration*, *Entwicklung*, *Skript-Konsole*, *Anwenden*:

   ```
   {
     payment = all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == "Baumarkt Musterhof").singleElement();
     club = all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == "Vereinskonto").singleElement();
     scriniariusMovePayments([$payment], $club, null);
   }
   ```

   → „Das Konto gehört zu einem anderen Bereich.“
3. Dasselbe an der Funktion vorbei:

   ```
   {
     payment = all(`scriniarius:Payment`).filter(p -> $p.get(`scriniarius:Payment#payee`) == "Baumarkt Musterhof").singleElement();
     club = all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == "Vereinskonto").singleElement();
     $payment.get(`scriniarius:Payment#postings`).filter(p -> $p.get(`scriniarius:Posting#amount`) > 0).singleElement().set(`scriniarius:Posting#account`, $club.get(`scriniarius:Dossier#account`));
   }
   ```

   → „Speichern nicht möglich“, denn „Vereinskonto“ gehört zu einem anderen Bereich.
4. Nur mit einem Sprachmodell oder einem verbundenen Assistenten (*Einstellungen*, *Verbundene Anwendungen*,
   *Assistenten verbinden*, *Lesen und ändern*): als `anna` bitten, die Zahlung an den Baumarkt auf das Vereinskonto zu
   buchen. → Der Assistent meldet, dass das Konto zu einem anderen Bereich gehört.
5. → Nichts hat sich geändert: „Reparaturen“ 80,00 EUR, „Vereinskonto“ 0,00 EUR.

## 1.7 Ohne Zugriff

1. Als `petra` anmelden, Seite *Akten*.
   → Im Baum steht nur „Vereinskonto“, und es gibt keine Wahl des Bereichs.
2. Seite *Suche*: „Musterziegel“. → *Keine Einträge*. Bei `anna` findet dieselbe Suche die Rechnung des Dachdeckers.

## 1.8 Ein Konto mit Zahlungen löschen

Als `anna`:

1. Die Zahlung an den Baumarkt noch einmal aufteilen wie in 1.2: „Reparaturen“ 50,00, „Anschaffungen“ 30,00.
2. „Anschaffungen“ auswählen, *Mehr* neben *Zahlung eintragen*, *Akte bearbeiten*, *Bearbeiten*, den Haken *Mit Konto*
   entfernen, *Speichern*.
   → Frage: „Konto der Akte „Anschaffungen“ löschen? Die Akte bleibt. Zahlungen auf dem Konto, die dann offen sind: 1“
3. *Ja*, *Schließen*.
   → „Anschaffungen“ hat kein „· EUR“ mehr. In „Girokonto“ und „Reparaturen“ hat die Zahlung den Status *Offen*. Ein
   Doppelklick öffnet sie: *Noch nicht zugeordnet: 30,00 EUR*.
   → „Girokonto“: weiter −80,00 und Saldo 1.729,80 EUR. „Reparaturen“: 50,00 EUR.

Wieder in Ordnung bringen:

4. „Anschaffungen“, *Mehr*, *Akte bearbeiten*, *Bearbeiten*, *Mit Konto* ankreuzen, *Speichern*, *Schließen*.
5. „Girokonto“, *Zahlungen*: die Zahlung ankreuzen, *Konto zuordnen*, „Anschaffungen“, *Zuordnen*.
   → Keine Zahlung ist mehr offen.

## Endstand

Hier fängt der nächste Ordner an.

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 1.729,80 |
| Einkommen | -2.500,00 |
| Anschaffungen | 30,00 |
| Reparaturen | 50,00 |
| Dach | 476,00 |
| Heizung | 214,20 |
| Vereinskonto | 0,00 |

Keine Zahlung ist offen. „Haus“ hat kein Konto. Der Kassenbon ist in „Reparaturen“, die Rechnungen sind in „Dach“ und
„Heizung“.

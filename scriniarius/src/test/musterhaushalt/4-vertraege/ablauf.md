# 4 Verträge

Strom, Versicherungen, Garage und Darlehen werden zu Verträgen. Scriniarius weiß dann, welche Zahlungen kommen, teilt
Sammelzahlungen auf und fragt, wenn etwas nicht passt. Der Ablauf fängt mit dem Endstand von
[3-zuordnung](../3-zuordnung/ablauf.md) an und geht von Juni 2025 bis April 2026. Deshalb stehen die Fälle in der
Reihenfolge der Ereignisse, nicht in der ihrer Nummern.

Dokumente:

- `girokonto-2025-06.pdf`, `girokonto-2025-07.pdf`, `girokonto-2025-08.pdf`, `girokonto-2025-09.pdf`,
  `girokonto-2025-10.pdf`, `girokonto-2025-11.pdf`, `girokonto-2025-12.pdf`, `girokonto-2026-01.pdf`,
  `girokonto-2026-02.pdf`, `girokonto-2026-03.pdf`, `girokonto-2026-04.pdf`: elf Auszüge
- `2022-01-03-Versicherungsschein-ZZ-333.pdf`, `2022-01-03-Versicherungsschein-WG-204.pdf`,
  `2022-01-03-Versicherungsschein-PH-118.pdf`: Zahnzusatz 60,00 und Wohngebäude 100,00 im Monat, Haftpflicht 25,00 im Jahr
- `2025-06-12-Beitrag-ZZ-333.pdf`: ab Juli 2025 63,00 im Monat
- `2026-01-05-Jahresauszug-990088.pdf`, `2026-04-10-Zwischenauszug-990088.pdf`: zwei Auszüge des Darlehens
- `2026-01-14-Jahresrechnung-4711.pdf`: Strom 2025, 1.200,00, davon noch 60,00 zu zahlen
- `2026-02-20-Kuendigung-4711.pdf`: der Stromvertrag endet am 31.03.2026
- `2026-02-24-Vertrag-88120.pdf`: der neue Stromvertrag, 90,00 im Monat
- `2026-04-16-Schlussrechnung-4711.pdf`: Strom Januar bis März 2026, 275,00, Guthaben 24,00

„→“ heißt: Das muss danach zu sehen sein. Alles geschieht als `anna` im Bereich „Familie Muster“. Ein Sprachmodell ist nicht
nötig. Ohne eines trägt Anna aus dem Brief ein, was Scriniarius wissen muss: das Dokument öffnen, *Bearbeiten*, die
Angaben, *Speichern*. Mit einem Sprachmodell stehen sie nach kurzer Zeit schon da; dann nur vergleichen. Das Datum des Briefs
kommt aus dem Namen der Datei. Die Zahl der offenen Punkte steht in der Navigation.

„Hochladen in „Strom““ heißt: Seite *Akten*, „Strom“, *Dokumente*, *Hochladen*. Das Dokument ist danach gleich geöffnet.
Auszüge kommen über *Eingang*, *Hochladen* und landen von selbst in „Familienkonto“.

Keine Zahl hängt davon ab, an welchem Tag nachgespielt wird, solange er nach April 2026 liegt.

## Vorbereitung

1. Seite *Akten*, *Neue Akte*: „Strom“, *Teil von* „Haus“, ohne Konto. Dann „Versicherungen“ auf der obersten Ebene, *Teil von* leer, ohne
   Konto.
2. „Familienkonto“, *Zahlungen*: das Gehalt der Muster AG vom 28.05.2025 ankreuzen, *Konto zuordnen*, „Einkommen“, *Ja, immer*
   ankreuzen, *Zuordnen*. Das Gehalt ist kein Vertrag: Es wird nur einsortiert.
   → „Einkommen“: 7 Zahlungen, Summe -17.500,00 EUR. *Offene Punkte*: 26.
3. *Offene Punkte*: eine Zahlung an „Stadtwerke Musterstadt“ auswählen, *Neuer Vertrag*.
   → Ausgefüllt sind *Partner* „Stadtwerke Musterstadt“, *Vertragsnummer* 4711, *Betrag* 95,00, *Erste Zahlung am* 05.12.2024 und
   der Name „Stadtwerke Musterstadt 4711“.
4. *Übergeordnete Akte* „Strom“, *Anlegen*.
   → Die sechs Abschläge sind von selbst dort: Summe 570,00 EUR. *Offene Punkte*: 20.
5. Ebenso eine Zahlung an „Garagenhof Musterring“: *Neuer Vertrag*, *Übergeordnete Akte* „Haus“, *Anlegen*. Es gibt kein Dokument
   und keine Vertragsnummer.
   → „Garagenhof Musterring“: Summe 330,00 EUR. *Offene Punkte*: 14.
6. Ebenso eine Zahlung an „Beispielbank Baufinanzierung“: *Neuer Vertrag*, *Darlehen* ankreuzen, *Restschuld* 190.000,00, *Restschuld
   am* 31.12.2024, *Zinssatz in % pro Jahr* 3, *Übergeordnete Akte* „Haus“, *Anlegen*.
   → „Beispielbank Baufinanzierung 990088“: Saldo -187.864,34 EUR. Darunter liegt „Zinsen“ mit der Summe 2.364,34 EUR.
   *Offene Punkte*: 8.
   → Im Januar 2025: 190.000,00 × 3 % ÷ 12 = 475,00 „Zinsen, berechnet“. Die Rate vom Dezember 2024 zählt nicht, sie ist in der
   Restschuld enthalten.
7. *Korrespondenten*, *Neuer Korrespondent*: „Musterschutz Versicherung AG“, *Anlegen*.

## 4.1 Der Versicherungsschein

1. In „Versicherungen“ `2022-01-03-Versicherungsschein-ZZ-333.pdf` hochladen. *Korrespondent* „Musterschutz Versicherung AG“,
   *Vertragsnummer* ZZ 333, *Regelmäßiger Betrag* 60,00, *Rhythmus* „Monatlich“, *Gültig ab* 10.01.2022.
   → *Offene Punkte*: 9, neu ist „Neuer Vertrag?“. Eine Akte für den Vertrag gibt es noch nicht.
2. Diesen Punkt auswählen, *Anlegen …*.
   → Der Dialog ist aus dem Versicherungsschein ausgefüllt.
3. *Anlegen*.
   → „Musterschutz ZZ 333“ liegt in „Versicherungen“, der Versicherungsschein darin. Alle sechs Abbuchungen der Versicherung
   stehen dort ganz, Summe 985,00 EUR: Von den Verträgen, die sie nennen, gibt es erst diesen.
   → *Offene Punkte*: 3, neu ist „Betrag weicht vom Vertrag ab“: „Am 10.12.2024 wurden 160,00 EUR gezahlt. Laut Vertrag waren 60,00
   EUR fällig.“ Darunter steht, was hier richtig ist: den anderen Vertrag anlegen. Nichts drücken, der nächste Fall tut das.

## 4.2 Eine Abbuchung für mehrere Verträge

1. In „Versicherungen“ `2022-01-03-Versicherungsschein-WG-204.pdf` hochladen: derselbe Korrespondent, WG 204, 100,00, „Monatlich“,
   10.01.2022.
   → *Offene Punkte*: 4.
2. „Neuer Vertrag?“ auswählen, *Anlegen …*, *Anlegen*.
   → Fünf Abbuchungen sind jetzt aufgeteilt: „Musterschutz WG 204“ Summe 500,00 EUR, „Musterschutz ZZ 333“ Summe 300,00 EUR.
   → *Offene Punkte*: 3. „Betrag weicht vom Vertrag ab“ ist von selbst weg. Die Abbuchung vom 10.01.2025 ist wieder offen: „Zusammen fällig: 160,00 EUR. Gezahlt: 185,00 EUR,
   also 25,00 EUR mehr.“
3. In „Versicherungen“ `2022-01-03-Versicherungsschein-PH-118.pdf` hochladen: derselbe Korrespondent, PH 118, 25,00, „Jährlich“,
   10.01.2022. „Neuer Vertrag?“ auswählen, *Anlegen …*, *Anlegen*.
   → Die 185,00 EUR vom 10.01.2025 sind aufgeteilt: 100,00, 60,00 und 25,00. *Offene Punkte*: 2.

## 4.4 Einer der Verträge ist nur im Januar fällig

1. „Musterschutz PH 118“, *Zahlungen*.
   → Nur die Zahlung vom 10.01.2025, Summe 25,00 EUR.
2. „Familienkonto“, *Zahlungen*: die Abbuchung vom 10.02.2025.
   → 160,00 EUR, aufgeteilt in 100,00 und 60,00. „Musterschutz WG 204“: Summe 600,00 EUR, „Musterschutz ZZ 333“: Summe 360,00 EUR.
3. Seite *Termine*.
   → Alle sechs Verträge stehen da als „Zahlung erwartet“: Darlehen 02.06.2025, Strom 05.06.2025, WG 204 und ZZ 333 am 10.06.2025,
   Garage 16.06.2025, PH 118 erst am 10.01.2026.

## 4.5 Ein Brief erhöht den Beitrag

1. `girokonto-2025-06.pdf` hochladen.
   → „Familienkonto“: Saldo 6.534,16 EUR. *Offene Punkte*: 3, neu ist der Kauf von „World ETF“ für 980,00.
2. In „Musterschutz ZZ 333“ `2025-06-12-Beitrag-ZZ-333.pdf` hochladen: derselbe Korrespondent, ZZ 333, 63,00, „Monatlich“,
   *Gültig ab* 01.07.2025.
   → *Offene Punkte*: 4, neu ist „Änderung eines Vertrags“.
3. Diesen Punkt auswählen.
   → „Neuer Betrag ab 10.07.2025: 63,00 EUR im Monat. Bis dahin 60,00 EUR im Monat.“
4. *Übernehmen*.
   → *Offene Punkte*: 3.
5. `girokonto-2025-07.pdf` hochladen.
   → „Familienkonto“: Saldo 7.663,56 EUR. Die Abbuchung vom 10.06.2025 ist in 100,00 und 60,00 aufgeteilt, die vom 10.07.2025 in
   100,00 und 63,00. „Musterschutz ZZ 333“: Summe 483,00 EUR. *Offene Punkte*: weiter 3.

## 4.12 Eine Zahlung bleibt aus

1. `girokonto-2025-08.pdf` hochladen.
   → „Familienkonto“: Saldo 8.814,71 EUR. *Termine*: „Garagenhof Musterring“, 16.09.2025, „Zahlung erwartet“.
2. `girokonto-2025-09.pdf` hochladen.
   → „Familienkonto“: Saldo 10.006,26 EUR. *Termine*: „Garagenhof Musterring“, 16.09.2025, „Zahlung ausgeblieben“, ganz oben.
   → In „Garagenhof Musterring“, *Zahlungen*, steht sie an diesem Tag in Rot. Summe 495,00 EUR. *Offene Punkte*: weiter 3.
3. `girokonto-2025-10.pdf` hochladen. Die Miete für September ist am 07.10.2025 nachgeholt.
   → „Familienkonto“: Saldo 11.077,61 EUR. *Termine*: „Garagenhof Musterring“, 16.11.2025, „Zahlung erwartet“. Summe 605,00 EUR.

## 4.10 Das Darlehen und sein Jahresauszug

1. `girokonto-2025-11.pdf` und `girokonto-2025-12.pdf` hochladen.
   → „Familienkonto“: Saldo 13.294,71 EUR.
   → „Beispielbank Baufinanzierung 990088“: Saldo -184.829,29 EUR. „Zinsen“: Summe 5.629,29 EUR, zwölf Zeilen „Zinsen,
   berechnet“.
2. In „Beispielbank Baufinanzierung 990088“ `2026-01-05-Jahresauszug-990088.pdf` hochladen. *Korrespondent* „Beispielbank
   Baufinanzierung“, *Vertragsnummer* 990088, *Zeitraum* 2025, *Darlehenszinsen* 5.629,29, *Restschuld* 184.829,29.
   → „Zinsen und Restschuld stimmen mit der Berechnung überein. Die Zinsen sind gebucht.“
   → „Zinsen“: statt der zwölf berechneten Zeilen eine gebuchte, die Summe ist weiter 5.629,29 EUR. *Offene Punkte*: weiter 3.

## 4.7 Die Jahresrechnung

1. In „Stadtwerke Musterstadt 4711“ `2026-01-14-Jahresrechnung-4711.pdf` hochladen. *Korrespondent* „Stadtwerke Musterstadt“,
   *Vertragsnummer* 4711, *Rechnungssumme* 1.200,00, *Betrag* 60,00, *Rechnungsnummer* SW-2026-0417, *Zeitraum* 2025.
   → „Abschläge 1.140,00 EUR, stimmt“. *Bezahlt*: „Offen“, es geht nur um die 60,00.
2. `girokonto-2026-01.pdf` hochladen.
   → „Familienkonto“: Saldo 14.347,46 EUR. Die Rechnung: „Bezahlt am 26.01.2026“. „Stadtwerke Musterstadt 4711“: Summe
   1.390,00 EUR.
   → *Offene Punkte*: 4, neu ist die Abbuchung der Versicherung über 190,00.

## 4.3 Eine Sammelzahlung passt nicht

1. *Offene Punkte*: die Zahlung vom 12.01.2026 an „Musterschutz Versicherung AG“ auswählen.
   → „Musterschutz PH 118“ 25,00, „Musterschutz WG 204“ 100,00 und „Musterschutz ZZ 333“ 63,00. „Zusammen fällig: 188,00 EUR.
   Gezahlt: 190,00 EUR, also 2,00 EUR mehr.“
2. *Auf diese Verträge aufteilen*. Die Haftpflicht ist teurer geworden: bei „Musterschutz PH 118“ 27,00 eintragen, *Übernehmen*.
   → *Offene Punkte*: weiter 4. Statt der Zahlung steht dort „Betrag weicht vom Vertrag ab“. Auswählen: „Am 12.01.2026 wurden 27,00 EUR gezahlt.
   Fällig waren am 10.01.2026 laut Vertrag 25,00 EUR.“
3. *Neuer Betrag*.
   → „Musterschutz PH 118“: Summe 52,00 EUR, „Musterschutz WG 204“: 1.400,00 EUR, „Musterschutz ZZ 333“: 861,00 EUR.
   *Offene Punkte*: 3.

## 4.6 Der Abschlag ist höher als sonst

1. `girokonto-2026-02.pdf` hochladen.
   → „Familienkonto“: Saldo 15.470,61 EUR. Der Abschlag von 102,00 ist schon gebucht: „Stadtwerke Musterstadt 4711“ Summe
   1.492,00 EUR.
   → *Offene Punkte*: 4, neu ist „Betrag weicht vom Vertrag ab“: „Am 05.02.2026 wurden 102,00 EUR gezahlt. Laut Vertrag waren 95,00
   EUR fällig.“ mit den Antworten *Neuer Betrag* und *Nur dieses Mal*.
2. *Neuer Betrag*.
   → *Offene Punkte*: 3.

## 4.9 Ein anderer Stromanbieter

1. In „Stadtwerke Musterstadt 4711“ `2026-02-20-Kuendigung-4711.pdf` hochladen. *Korrespondent* „Stadtwerke Musterstadt“,
   *Vertragsnummer* 4711, *Vertrag endet am* 31.03.2026.
   → *Offene Punkte*: 4, neu ist „Änderung eines Vertrags“: „Endet am 31.03.2026.“
2. *Übernehmen*.
   → *Offene Punkte*: 3.
3. *Korrespondenten*, *Neuer Korrespondent*: „Ökostrom Musterwind GmbH“, *Anlegen*.
4. In „Strom“ `2026-02-24-Vertrag-88120.pdf` hochladen: dieser Korrespondent, *Vertragsnummer* 88120, *Regelmäßiger Betrag* 90,00,
   *Rhythmus* „Monatlich“, *Gültig ab* 07.04.2026. „Neuer Vertrag?“ auswählen, *Anlegen …*, *Anlegen*.
   → „Strom“ enthält beide: „Stadtwerke Musterstadt 4711“ und „Ökostrom Musterwind 88120“. *Offene Punkte*: 3.
5. `girokonto-2026-03.pdf` hochladen.
   → „Familienkonto“: Saldo 16.595,06 EUR. „Stadtwerke Musterstadt 4711“: Summe 1.594,00 EUR.
   → *Termine*: „Ökostrom Musterwind 88120“, 07.04.2026. Der alte Vertrag steht nicht mehr da.

## 4.11 Die Bank nennt andere Zinsen

1. In „Beispielbank Baufinanzierung 990088“ `2026-04-10-Zwischenauszug-990088.pdf` hochladen. *Korrespondent* „Beispielbank
   Baufinanzierung“, *Vertragsnummer* 990088, *Zeitraum* 01/2026–03/2026, *Darlehenszinsen* 1.475,37, *Restschuld* 183.604,66.
   → *Offene Punkte*: 4, neu ist „Darlehensauszug weicht ab“.
2. Diesen Punkt auswählen.
   → „Zinsen: 1.475,37 EUR laut Bank, 1.382,93 EUR berechnet, Unterschied +92,44 EUR“, „Restschuld: 183.604,66 EUR laut Bank,
   183.512,22 EUR berechnet, Unterschied +92,44 EUR“ und „Mit einem Zinssatz von 3,20 % statt 3,00 % würde beides stimmen.“
3. Der neue Zinssatz steht im Auszug. „Beispielbank Baufinanzierung 990088“, *Mehr*, *Neuer Betrag*: *Betrag* 900,00, *Erste Zahlung am*
   02.01.2026, *Zinssatz in % pro Jahr* 3,2, *Übernehmen*.
   → Der offene Punkt ist von selbst weg. *Offene Punkte*: 3. Die Zinsen sind gebucht: Saldo -183.604,66 EUR, „Zinsen“
   Summe 7.104,66 EUR.

## 4.8 Schlussrechnung mit Guthaben

1. In „Stadtwerke Musterstadt 4711“ `2026-04-16-Schlussrechnung-4711.pdf` hochladen. *Korrespondent* „Stadtwerke Musterstadt“,
   *Vertragsnummer* 4711, *Rechnungssumme* 275,00, *Betrag* 24,00, *Guthaben* ankreuzen, *Rechnungsnummer* SW-2026-0931, *Zeitraum*
   01/2026–03/2026.
   → „Abschläge 299,00 EUR, stimmt“. Zu zahlen ist nichts, *Offene Punkte*: weiter 3.
2. `girokonto-2026-04.pdf` hochladen.
   → „Familienkonto“: Saldo 17.750,71 EUR. Die Rechnung: *Erstattung* „Erstattet am 28.04.2026“.
   → „Stadtwerke Musterstadt 4711“: Summe 1.570,00 EUR. Die Erstattung hat den Strom um 24,00 billiger gemacht. „Ökostrom
   Musterwind 88120“: Summe 90,00 EUR.

## Endstand

Hier fängt der nächste Ordner an.

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 0,00 |
| Familienkonto | 17.750,71 |
| Einkommen | -45.000,00 |
| Lebensmittel | 2.643,35 |
| Anschaffungen | 124,89 |
| Bargeld | 155,00 |
| Reparaturen | 834,25 |
| Dach | 1.506,60 |
| Heizung | 357,20 |
| Stadtwerke Musterstadt 4711 | 1.570,00 |
| Ökostrom Musterwind 88120 | 90,00 |
| Garagenhof Musterring | 935,00 |
| Beispielbank Baufinanzierung 990088 | -183.194,27 |
| Zinsen | 7.594,27 |
| Musterschutz WG 204 | 1.700,00 |
| Musterschutz ZZ 333 | 1.050,00 |
| Musterschutz PH 118 | 52,00 |
| Vereinskonto | 535,00 |

Vom April 2026 sind die Zinsen berechnet, bis März 2026 gebucht.

| Offene Punkte | Familie Muster | Verein Muster |
| --- | --- | --- |
| Zahlung ohne Zuordnung | 2 | 3 |
| Kein Parser | 1 | 0 |
| Eingang | 0 | 0 |

Auf *Termine* steht, jeweils als „Zahlung erwartet“:

| Tag | Vertrag | Betrag in EUR |
| --- | --- | --- |
| 02.05.2026 | Beispielbank Baufinanzierung 990088 | 900,00 |
| 07.05.2026 | Ökostrom Musterwind 88120 | 90,00 |
| 10.05.2026 | Musterschutz WG 204 | 100,00 |
| 10.05.2026 | Musterschutz ZZ 333 | 63,00 |
| 16.05.2026 | Garagenhof Musterring | 55,00 |
| 10.01.2027 | Musterschutz PH 118 | 27,00 |

Offen geblieben sind mit Absicht zwei Zahlungen, die auf das Depot in Ordner 5 warten: die Dividende der ACME AG vom 14.03.2025
über 24,00 und der Kauf von 7 Anteilen „World ETF“ vom 03.06.2025 über 980,00. Der unbekannte Auszug der Sparbank ist seit
Ordner 2 offen, die drei Zahlungen des Vereins auch. Unbezahlt ist weiter die Rechnung E-2025-311 des Elektrikers.

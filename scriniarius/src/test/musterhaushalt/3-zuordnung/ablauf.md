# 3 Zuordnung

Aus Zahlungen vom Kontoauszug werden Ausgaben, die auf dem richtigen Konto stehen, und aus Rechnungen bezahlte. Der Ablauf
fängt mit dem Endstand von [2-bankdokumente](../2-bankdokumente/ablauf.md) an.

Dokumente:

- `girokonto-2025-04.pdf`, `girokonto-2025-05.pdf`: die Auszüge von April und Mai 2025
- `2025-03-04-Rechnung-D-2025-031.pdf`, `2025-04-02-Rechnung-D-2025-044.pdf`, `2025-04-14-Rechnung-D-2025-052.pdf`: drei
  Rechnungen der Dachdeckerei, 345,10, 297,50 und 238,00
- `2025-04-07-Rechnung-H-25-0188.pdf`: Heizungsbau, 100,00, bis zum 17.04.2025 mit 2 % Skonto
- `2025-04-08-Rechnung-S-2025-90.pdf`: Schornsteinfeger, 45,00
- `2025-04-09-Rechnung-V-2025-07.pdf`: Vermessungsbüro, 595,00
- `2025-04-10-Rechnung-M-2025-118.pdf`: Malerbetrieb, 100,00
- `2025-04-15-Rechnung-E-2025-310.pdf`, `2025-04-16-Rechnung-E-2025-311.pdf`: zwei Rechnungen des Elektrikers, je 89,25

„→“ heißt: Das muss danach zu sehen sein. Alles geschieht als `anna` im Bereich „Familie Muster“. Ein Sprachmodell ist nicht
nötig. Ohne eines trägt Anna aus der Rechnung ein, was Scriniarius wissen muss: das Dokument öffnen, *Bearbeiten*, die
Angaben, *Speichern*. Mit einem Sprachmodell stehen sie nach kurzer Zeit schon da; dann nur vergleichen. Das Datum der
Rechnung kommt aus dem Namen der Datei. Die Zahl der offenen Punkte steht in der Navigation.

„Hochladen in „Dach““ heißt: Seite *Akten*, „Dach“, *Dokumente*, *Hochladen*. Das Dokument ist danach gleich geöffnet.

## Vorbereitung

1. Seite *Akten*, *Neue Akte*, auf der obersten Ebene, *Teil von* leer: „Lebensmittel“ und „Bargeld“, beide *Mit Konto*, ohne
   *Hat einen Saldo*.
2. Zwei Akten in „Haus“, beide ohne Konto: „Baupläne“ und „Garten“.
3. Seite *Korrespondenten*, *Neuer Korrespondent*: „Elektro Musterstrom“, *Anlegen*.
4. In „Reparaturen“ `2025-04-15-Rechnung-E-2025-310.pdf` hochladen und eintragen: *Korrespondent* „Elektro Musterstrom“,
   *Betrag* 89,25, *Rechnungsnummer* E-2025-310. Ebenso `2025-04-16-Rechnung-E-2025-311.pdf` mit 89,25 und E-2025-311.
   → Beide: *Bezahlt* „Offen“. *Offene Punkte*: weiter 34.

## 3.1 Immer hier zuordnen

1. „Familienkonto“, *Zahlungen*: die Zahlung vom 06.12.2024 an „Supermarkt Musterkorb“ ankreuzen, *Konto zuordnen*,
   „Lebensmittel“.
   → Frage: Zahlungen an „Supermarkt Musterkorb“ immer hier zuordnen?
2. *Ja, immer* ankreuzen.
   → „Passt auf 7 weitere offene Zahlungen.“
3. *Zuordnen*.
   → „Lebensmittel“: 8 Zahlungen, Summe 598,15 EUR. *Offene Punkte*: 26.

## 3.2 Nur diese eine Zahlung

1. „Familienkonto“, *Zahlungen*: die Zahlung vom 08.01.2025 an „Versandhaus Musterpaket“ ankreuzen, *Konto zuordnen*,
   „Anschaffungen“, *Ja, immer* leer lassen, *Zuordnen*.
   → Die Zahlung vom 19.03.2025 an dasselbe Versandhaus ist weiter offen. *Offene Punkte*: 25.
2. Diese ankreuzen, die vom 08.01.2025 nicht mehr, *Konto zuordnen*, „Anschaffungen“.
   → Es wird wieder gefragt, ob immer hier zugeordnet werden soll.
3. Ohne *Ja, immer*: *Zuordnen*.
   → „Anschaffungen“: Summe 124,89 EUR. *Offene Punkte*: 24.

## 3.3 Erst die Rechnung, dann der Auszug

1. In „Dach“ `2025-04-02-Rechnung-D-2025-044.pdf` hochladen. *Betrag* 297,50, *Rechnungsnummer* D-2025-044.
   → *Bezahlt*: „Offen“.
2. *Eingang*, *Hochladen*: `girokonto-2025-04.pdf`.
   → „Kontoauszug April 2025“ liegt in „Familienkonto“, Saldo 5.426,16 EUR.
   → Die Rechnung in „Dach“: „Bezahlt am 11.04.2025“. „Dach“: Summe 773,50 EUR.
   → „Lebensmittel“: Summe 759,90 EUR. Die beiden Einkäufe vom April sind von selbst dort.
   → *Offene Punkte*: 34.

## 3.4 Erst der Auszug, dann die Rechnung

1. In „Dach“ `2025-03-04-Rechnung-D-2025-031.pdf` hochladen. *Betrag* 345,10, *Rechnungsnummer* D-2025-031.
   → Sofort nach dem Speichern: „Bezahlt am 12.03.2025“. „Dach“: Summe 1.118,60 EUR. *Offene Punkte*: 33.

## 3.5 Skonto

1. In „Heizung“ `2025-04-07-Rechnung-H-25-0188.pdf` hochladen. *Betrag* 100,00, *Rechnungsnummer* H-25-0188, *Skonto in %* 2,
   *Skonto bis* 17.04.2025.
   → „Bezahlt am 14.04.2025“, obwohl nur 98,00 gezahlt sind. „Heizung“: Summe 312,20 EUR. *Offene Punkte*: 32.

## 3.6 Nur ein Teil ist bezahlt

1. In „Reparaturen“ `2025-04-10-Rechnung-M-2025-118.pdf` hochladen. *Betrag* 100,00, *Rechnungsnummer* M-2025-118.
   → *Bezahlt*: „Offen“. *Offene Punkte*: weiter 32.
2. Seite *Offene Punkte*: die Zahlung vom 17.04.2025 an „Malerbetrieb Musterpinsel“ auswählen, *Zahlung weicht von Rechnung
   ab*.
   → „Die Rechnung lautet auf 100,00 EUR, es fehlen also 40,00 EUR“, mit den Antworten *Bezahlt, Rest erlassen*, *Rest noch
   offen* und *Gehören nicht zusammen*.
3. *Rest noch offen*.
   → Die Rechnung: „Rest offen: 40,00 EUR“. „Reparaturen“: Summe 110,00 EUR. *Offene Punkte*: 31.

## 3.7 Die Akte der Rechnung hat kein Konto

1. In „Baupläne“ `2025-04-09-Rechnung-V-2025-07.pdf` hochladen. *Betrag* 595,00, *Rechnungsnummer* V-2025-07.
   → „Bezahlt am 16.04.2025“. *Offene Punkte*: weiter 31, denn die Zahlung hat noch kein Konto.
2. *Offene Punkte*: die Zahlung an „Vermessungsbüro Musterpunkt“ auswählen.
   → „Sie gehört zur Rechnung „Rechnung-V-2025-07“. In deren Akte gibt es kein Konto dafür: Baupläne.“
3. *Rechnung auch in eine andere Akte legen*, „Reparaturen“, *Ablegen*.
   → „Reparaturen“: Summe 705,00 EUR. *Offene Punkte*: 30.

## 3.8 Die Rechnung liegt in zwei Akten

1. In „Dach“ `2025-04-14-Rechnung-D-2025-052.pdf` hochladen, noch nichts eintragen.
2. Zurück zur Liste *Dokumente* von „Dach“, „Rechnung-D-2025-052“ ankreuzen, *Akte zuordnen*, „Garten“, *Zuordnen*.
3. Das Dokument öffnen. *Betrag* 238,00, *Rechnungsnummer* D-2025-052.
   → *Akten*: „Dach“ und „Garten“. „Bezahlt am 22.04.2025“. Nur „Dach“ hat ein Konto, also steht die Zahlung dort: Summe
   1.356,60 EUR. *Offene Punkte*: 29.

## 3.9 Zwei Akten mit demselben Kennzeichen

1. *Korrespondenten*, *Neuer Korrespondent*: „Dachdeckerei Musterziegel GmbH“, *Anlegen*.
2. *Akten*, „Reparaturen“, *Mehr*, *Akte bearbeiten*, *Bearbeiten*. Bei *Kennzeichen* *Hinzufügen*, *Korrespondent*
   „Dachdeckerei Musterziegel GmbH“, *Speichern*, *Schließen*. Dasselbe bei „Dach“.
   → *Offene Punkte*: weiter 29.
3. *Eingang*, *Hochladen*: `girokonto-2025-05.pdf`.
   → „Familienkonto“: Saldo 6.379,41 EUR. *Offene Punkte*: 34.
   → Die Anzahlung vom 13.05.2025 an die Dachdeckerei, 150,00, steht in „Dach“, der inneren der beiden Akten: Summe
   1.506,60 EUR. An der Zahlung steht: „Automatisch zugeordnet: Dach, wegen Dachdeckerei Musterziegel GmbH“.
   → Der Rest an den Malerbetrieb ist auch dabei: „Rechnung-M-2025-118“ ist „Bezahlt am 19.05.2025“, „Reparaturen“: Summe
   745,00 EUR.
   → „Lebensmittel“: Summe 906,65 EUR.

## 3.10 Bargeld

1. „Familienkonto“, *Zahlungen*: die Zahlung vom 13.02.2025 an „Geldautomat Musterplatz“ ankreuzen, *Konto zuordnen*,
   „Bargeld“, *Zuordnen*.
   → „Bargeld“: Summe 200,00 EUR. *Offene Punkte*: 33.
2. In „Heizung“ `2025-04-08-Rechnung-S-2025-90.pdf` hochladen. *Betrag* 45,00, *Rechnungsnummer* S-2025-90.
   → *Bezahlt*: „Offen“.
3. *Mehr*, *Bar bezahlt*.
   → *Vom Konto* ist leer, denn noch nie wurde bar bezahlt. *Datum* ist heute, *Betrag* 45,00.
4. *Vom Konto* „Bargeld“, *Datum* 10.04.2025, *Eintragen*.
   → „Bezahlt am 10.04.2025“. „Bargeld“: Summe 155,00 EUR, „Heizung“: Summe 357,20 EUR. *Offene Punkte*: weiter 33.

## 3.11 Zwei Rechnungen passen gleich gut

1. *Offene Punkte*: die Zahlung vom 24.04.2025 an „Elektro Musterstrom“ auswählen.
   → „Mehrere Rechnungen passen. Zu welcher gehört die Zahlung?“ Darunter stehen „Rechnung-E-2025-310“ und
   „Rechnung-E-2025-311“.
2. Bei „Rechnung-E-2025-310“ *Gehört zu dieser Rechnung*.
   → Diese Rechnung ist „Bezahlt am 24.04.2025“, „Rechnung-E-2025-311“ bleibt „Offen“. „Reparaturen“: Summe 834,25 EUR.
   *Offene Punkte*: 32.

## Endstand

Hier fängt der nächste Ordner an.

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 0,00 |
| Familienkonto | 6.379,41 |
| Einkommen | -2.500,00 |
| Lebensmittel | 906,65 |
| Anschaffungen | 124,89 |
| Bargeld | 155,00 |
| Reparaturen | 834,25 |
| Dach | 1.506,60 |
| Heizung | 357,20 |
| Vereinskonto | 535,00 |

| Offene Punkte | Familie Muster | Verein Muster |
| --- | --- | --- |
| Zahlung ohne Zuordnung | 31 | 3 |
| Kein Parser | 1 | 0 |
| Eingang | 0 | 0 |

In „Familienkonto“ liegen sechs Auszüge und die exportierten Umsätze.

Offen geblieben sind mit Absicht die Zahlungen, für die es noch keinen Vertrag und kein Depot gibt: je sechs, von Dezember 2024
bis Mai 2025, an Beispielbank Baufinanzierung, Stadtwerke Musterstadt, Musterschutz Versicherung AG und Garagenhof Musterring,
sechs Gehälter der Muster AG und die Dividende der ACME AG. Die nächsten Ordner brauchen sie. Unbezahlt ist die Rechnung
E-2025-311 des Elektrikers.

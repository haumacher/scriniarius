# 6 Auswertungen

Was hat das Haus in jedem Jahr gekostet, und was hat die Familie? Die Antworten stehen schon da: Scriniarius rechnet sie aus dem aus, was
in den Ordnern vorher gebucht ist. Der Ablauf fängt mit dem Endstand von [5-depot](../5-depot/ablauf.md) an. Neu sind nur zwei Auszüge
für den Juli und den August 2026 und ein Brief der Schule.

Dokumente:

- `girokonto-2026-07.pdf`, `girokonto-2026-08.pdf`: zwei Auszüge des Girokontos
- `2026-08-19-Elternbrief.pdf`: ein Brief ohne Rechnung und ohne Betrag

„→“ heißt: Das muss danach zu sehen sein. Alles geschieht als `anna` im Bereich „Familie Muster“, nur der neue Bereich in 6.9 als `root`.
Ein Sprachmodell braucht nur die Frage an Albert in 6.8. „Hochladen“ heißt hier: Seite *Eingang*, *Hochladen*.

Keine Zahl hängt davon ab, an welchem Tag nachgespielt wird, solange er nach August 2026 liegt. Ab 2027 hat „Vermögen“ in 6.7 vorn eine
Spalte mehr für jedes weitere Jahr: Der Saldo von „Geliehen an Toni“ läuft dort weiter.

## 6.1 Das Haus in drei Jahren

1. Seite *Akten*, „Haus“.
   → „Haus“ hat kein Konto und zeigt gleich seine *Auswertung*: eine Zeile für jede Akte darunter, eine Spalte für jedes Jahr.

   | Wofür | 2026 bis 30.06.2026 | 2025 | 2024 |
   | --- | --- | --- | --- |
   | Zinsen (Beispielbank Baufinanzierung 990088) | 2.940,92 | 5.629,29 | |
   | Garagenhof Musterring | 330,00 | 660,00 | 55,00 |
   | Reparaturen | | 1.957,85 | 740,20 |
   | Strom | 605,00 | 1.140,00 | 95,00 |
   | Ausgaben | 3.875,92 | 9.387,14 | 890,20 |

   → Unter der Tabelle: 2026 sind von den Zinsen 1.465,55 EUR berechnet. Den letzten Auszug des Darlehens gibt es für März.
   → Darunter für sich, in keiner Summe: *Stand am Ende des Jahres* des Darlehens, 2026 -182.370,21, 2025 -184.829,29 und 2024
   -190.000,00. Die Raten sind keine Ausgabe, nur die Zinsen.

## 6.2 Woraus eine Zahl besteht

1. In der Zeile „Strom“ auf die Zahl von 2025 klicken.
   → „Strom 2025“, Summe 1.140,00 EUR: die zwölf Abschläge zu 95,00. Die 60,00 der Jahresrechnung sind erst im Januar 2026 bezahlt und
   zählen dort.
2. *Auswertung* über der Liste, dann in der Zeile „Ausgaben“ auf die Zahl von 2024.
   → Summe 890,20 EUR, fünf Zahlungen: 50,00 vom Baumarkt (von 80,00), 476,00 Dach, 214,20 Heizung, 95,00 Strom und 55,00 Garage.

## 6.3 Eine Akte mit eigenen Zahlungen und Unterakten

1. „Reparaturen“, *Auswertung* neben *Zahlungen*.
   → Was in der Akte selbst gebucht ist, hat eine eigene Zeile. Die Summen sind die der Zeile „Reparaturen“ bei „Haus“.

   | Wofür | 2025 | 2024 |
   | --- | --- | --- |
   | Direkt in „Reparaturen“ | 784,25 | 50,00 |
   | Dach | 1.030,60 | 476,00 |
   | Heizung | 143,00 | 214,20 |
   | Ausgaben | 1.957,85 | 740,20 |

## 6.4 Akten ohne Konto: Garten und Steuerjahr

1. *Neue Akte* „Steuerjahr 2025“ auf der obersten Ebene, *Teil von* leer, ohne Konto.
2. „Familienkonto“, *Zahlungen*, bei *Suchen* „Rechnung“ eingeben. Drei Zahlungen ankreuzen: vom 11.04.2025 über 297,50, vom 14.04.2025
   über 98,00 und vom 22.04.2025 über 238,00. Eine davon mit der Maus im Baum auf „Steuerjahr 2025“ ziehen, die beiden anderen kommen mit.
   Dann das Feld *Suchen* wieder leeren: Es gilt sonst auch für die Zahlungen der anderen Akten.
   → „Steuerjahr 2025“ zeigt die drei Zahlungen, 2025: 633,50 EUR. Gebucht sind sie weiter bei „Dach“ und „Heizung“.
3. „Garten“, in „Haus“.
   → Eine Zahlung, 2025: 238,00 EUR. Sie ist hier, weil ihre Rechnung „Rechnung-D-2025-052“ in „Garten“ liegt. Dieselbe Zahlung
   steht auch in „Steuerjahr 2025“.
4. „Familienkonto“, *Zahlungen*, *Suchen* „302-2954“: die Zahlung vom 19.03.2025 an „Versandhaus Musterpaket“ über 54,90 auf „Garten“
   ziehen. Es war der Gartenschlauch. *Suchen* wieder leeren.
   → „Garten“: zwei Zahlungen, 2025: 292,90 EUR.
   → „Haus“: neu ist die Zeile „Garten“ mit 54,90 in 2025, die Ausgaben sind 9.442,04. Diese Zahlung ist bei „Anschaffungen“
   gebucht, also nicht im Haus, und zählt hier, weil sie in „Garten“ liegt. Die 238,00 zählen weiter bei „Reparaturen“: Dort sind sie
   gebucht.

## 6.5 Die Zahlung und ihre Rechnung in derselben Akte

1. „Garten“: die Zahlung vom 22.04.2025 mit einem Doppelklick öffnen, *Bearbeiten*, unter *Weitere Akten* zu „Steuerjahr 2025“ auch
   „Garten“ wählen, *Speichern*.
   → Die Zahlung ist jetzt zweimal mit „Garten“ verbunden: selbst und durch ihre Rechnung.
2. *Zahlungen* über der Zahlung.
   → „Garten“: weiter zwei Zahlungen, 2025: 292,90 EUR. Jede zählt einmal. Auch bei „Haus“ hat sich nichts geändert.

## 6.6 Ein Auszug fehlt

1. *Neue Akte* „Vermögen“ auf der obersten Ebene, *Teil von* leer, ohne Konto. „Familienkonto“, „Girokonto“ und „Sparkonto“ mit der Maus im
   Baum auf „Vermögen“ ziehen.
   → „Vermögen“ zeigt den *Stand am Ende des Jahres* von „Familienkonto“: 2026 22.036,69, 2025 13.294,71 und 2024 2.884,25. „Girokonto“
   war Ende 2024 schon leer und fehlt deshalb, „Sparkonto“ hat kein Konto.
2. `girokonto-2026-08.pdf` hochladen, noch nicht den vom Juli.
   → „Familienkonto“: Saldo 23.027,09 EUR. Zwischen Juni und August steht in Rot „Auszug fehlt“, 01.07.2026 bis 31.07.2026,
   -143,05.
   → „Vermögen“: in Rot „Unerklärt“, 143,05 in der Spalte „2026 bis 31.08.2026“. Es ist in keiner Summe. Ein Klick auf die Zahl nennt
   das Konto und den Zeitraum.
   → *Offene Punkte*: weiter 1.
3. `girokonto-2026-07.pdf` hochladen.
   → Die rote Zeile ist weg, bei „Familienkonto“ und bei „Vermögen“. Der Saldo ist weiter 23.027,09 EUR.
   → *Offene Punkte*: 3, neu sind das Ferienhaus für 1.480,00 und 200,00 von Toni Beispiel.
4. *Neue Akte* „Urlaub“ auf der obersten Ebene, *Teil von* leer, *Mit Konto*, ohne *Hat einen Saldo*.
5. *Offene Punkte*: die Zahlung an „Ferienhaus Musterstrand“ auswählen, *Konto zuordnen*, „Urlaub“, *Ja, immer* leer lassen, *Zuordnen*.
   → „Urlaub“: Summe 1.480,00 EUR. *Offene Punkte*: 2.

## 6.7 Geld, das verliehen ist

Toni, ein Freund der Familie, hat im November 2024 für den Umzug 500,00 geliehen bekommen. Anna hatte das nie eingetragen: Am Tag vorher kamen
500,00 Weihnachtsgeld, und der Saldo stimmte am Ende trotzdem.

1. „Vermögen“ auswählen, *Neue Akte* „Geliehen an Toni“, *Mit Konto* und *Hat einen Saldo* ankreuzen, *Anlegen*.
2. „Girokonto“, *Zahlung eintragen*: *Eingenommen*, 500,00, 28.11.2024, „Muster AG“, „Weihnachtsgeld 2024“, *Wofür* „Einkommen“, *Eintragen*.
3. Noch einmal *Zahlung eintragen*: *Ausgegeben*, 500,00, 29.11.2024, „Toni Beispiel“, „Geliehen für den Umzug“, *Wofür* „Geliehen an Toni“,
   *Eintragen*.
   → „Girokonto“: Saldo weiter 0,00 EUR.
   → „Vermögen“: „Geliehen an Toni“ mit 500,00 in 2024, 2025 und 2026. Der Saldo läuft über die Jahre weiter. Eine Ausgabe ist es
   nicht: Eine Tabelle *Ausgaben und Einnahmen* gibt es hier nicht.
4. *Offene Punkte*: die Zahlung von „Toni Beispiel“ über 200,00 auswählen, *Konto zuordnen*, „Geliehen an Toni“, *Zuordnen*.
   → „Vermögen“: 2026 sind es noch 300,00, 2025 und 2024 weiter 500,00. *Offene Punkte*: 1.

## 6.8 Albert fragen

Diese Frage braucht ein Sprachmodell. Ohne eines gibt es keine Antwort; dann nur Schritt 1.

1. „Strom“, in „Haus“.
   → *Auswertung*: Ausgaben 2025 1.140,00.
2. Albert öffnen, unten rechts, und fragen: „Was haben wir 2025 für Strom bezahlt?“
   → Er nennt dieselbe Zahl, 1.140,00 EUR. Er rechnet nicht selbst, sondern fragt die Auswertung der Akte ab. Der Test prüft nur diese
   Abfrage.

## 6.9 Ein Bereich ohne Konten

1. Als `root`: *Administration*, *Zugriffskontrolle*, *Bereiche*, *Neuer Bereich*, „Lina Muster“, Mitglied Anna Muster, *Anlegen*.
2. Wieder als `anna`: oben links den Bereich „Lina Muster“ wählen.
   → In der Navigation fehlt *Offene Punkte*.
3. Seite *Akten*, *Neue Akte* „Schule“, darin `2026-08-19-Elternbrief.pdf` hochladen.
   → „Schule“ zeigt ihre Dokumente. Von Zahlungen oder einer *Auswertung* ist nirgends etwas zu sehen, *Termine* ist leer.
4. Zurück zum Bereich „Familie Muster“.

## 6.10 Alles am Ende

1. Jeden Saldo mit dem letzten Dokument der Bank vergleichen.
   → Alle stimmen.

   | Konto | Letztes Dokument der Bank | Es nennt | In Scriniarius |
   | --- | --- | --- | --- |
   | „Familienkonto“ | Auszug vom 31.08.2026 | 23.027,09 | Saldo 23.027,09 |
   | „Vereinskonto“, Bereich „Verein Muster“ | Auszug vom 31.01.2025 | 535,00 | Saldo 535,00 |
   | „Beispielbank Baufinanzierung 990088“ | Zwischenauszug vom 31.03.2026 | Restschuld 183.604,66 | Saldo am 31.03.2026 -183.604,66 |
   | „Depot“ | Depotauszug vom 31.12.2025 | World ETF 15, ACME AG 20 | dieselben Stücke an diesem Tag |

   „Girokonto“ ist von Hand geführt und mit dem Umzug leer. Seit dem Depotauszug sind 20 Aktien dazugekommen, 40 Aktien und 6 Anteile verkauft: Es bleiben 9 „World
   ETF“.
2. *Offene Punkte*, *Eingang* und *Termine*, in beiden Bereichen.
   → Nur, was beim [Endstand](#endstand) steht.

## Endstand

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 0,00 |
| Familienkonto | 23.027,09 |
| Geliehen an Toni | 300,00 |
| Einkommen | -55.500,00 |
| Lebensmittel | 3.269,85 |
| Anschaffungen | 124,89 |
| Urlaub | 1.480,00 |
| Bargeld | 155,00 |
| Reparaturen | 834,25 |
| Dach | 1.506,60 |
| Heizung | 357,20 |
| Stadtwerke Musterstadt 4711 | 1.570,00 |
| Ökostrom Musterwind 88120 | 450,00 |
| Garagenhof Musterring | 1.155,00 |
| Beispielbank Baufinanzierung 990088 | -181.541,75 |
| Zinsen | 9.541,75 |
| Musterschutz WG 204 | 2.100,00 |
| Musterschutz ZZ 333 | 1.302,00 |
| Musterschutz PH 118 | 52,00 |
| Erträge | -24,00 |
| Gebühren | 14,80 |
| Steuern | 75,22 |
| Vereinskonto | 535,00 |

„Depot“ ist, wie es am [Ende von 5-depot](../5-depot/ablauf.md#endstand) war: 9 Stück „World ETF“, „ACME AG“ verkauft.

Die Auswertung von „Haus“:

| Wofür | 2026 bis 31.08.2026 | 2025 | 2024 |
| --- | --- | --- | --- |
| Zinsen (Beispielbank Baufinanzierung 990088) | 3.912,46 | 5.629,29 | |
| Garagenhof Musterring | 440,00 | 660,00 | 55,00 |
| Garten | | 54,90 | |
| Reparaturen | | 1.957,85 | 740,20 |
| Strom | 785,00 | 1.140,00 | 95,00 |
| Ausgaben | 5.137,46 | 9.442,04 | 890,20 |
| Stand: Beispielbank Baufinanzierung 990088 | -181.541,75 | -184.829,29 | -190.000,00 |

Die Auswertung von „Vermögen“:

| Wofür | 2026 bis 31.08.2026 | 2025 | 2024 |
| --- | --- | --- | --- |
| Stand: Familienkonto | 23.027,09 | 13.294,71 | 2.884,25 |
| Stand: Geliehen an Toni | 300,00 | 500,00 | 500,00 |

| Offene Punkte | Familie Muster | Verein Muster |
| --- | --- | --- |
| Zahlung ohne Zuordnung | 0 | 3 |
| Kein Parser | 1 | 0 |
| Eingang | 0 | 0 |

Auf *Termine* steht, jeweils als „Zahlung erwartet“:

| Tag | Vertrag | Betrag in EUR |
| --- | --- | --- |
| 02.09.2026 | Beispielbank Baufinanzierung 990088 | 900,00 |
| 07.09.2026 | Ökostrom Musterwind 88120 | 90,00 |
| 10.09.2026 | Musterschutz WG 204 | 100,00 |
| 10.09.2026 | Musterschutz ZZ 333 | 63,00 |
| 16.09.2026 | Garagenhof Musterring | 55,00 |
| 10.01.2027 | Musterschutz PH 118 | 27,00 |

Offen geblieben sind mit Absicht:

- „Kein Parser“: die Umsätze der Sparbank Nordlicht aus Ordner 2. Scriniarius kennt diese Bank nicht.
- Die drei Zahlungen des Vereins: Er hat nur das Vereinskonto und noch keine Akten für das, wofür er Geld ausgibt und bekommt.
- Die Rechnung E-2025-311 von Elektro Musterstrom über 89,25: Sie ist nicht bezahlt. Das steht am Dokument und ist kein offener Punkt.
- Die Zinsen des Darlehens sind von April bis August 2026 berechnet, bis der nächste Auszug der Bank kommt.

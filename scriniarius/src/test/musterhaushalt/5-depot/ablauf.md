# 5 Depot

Die Familie hat Wertpapiere: einen Fonds, den „World ETF“, und Aktien der ACME AG. Aus den Abrechnungen der Bank werden Bestände,
Käufe, Verkäufe und der Gewinn jedes Jahres. Der Ablauf fängt mit dem Endstand von [4-vertraege](../4-vertraege/ablauf.md) an.
Die ersten Käufe sind von 2023, die letzten Verkäufe vom Juni 2026. Anna lädt hoch, was sie im Ordner findet, nicht der Reihe
nach. Deshalb stehen die Fälle nicht in der Reihenfolge ihrer Nummern.

Dokumente:

- `2023-03-01-Kauf-World-ETF.pdf`, `2023-09-01-Kauf-World-ETF.pdf`, `2025-05-30-Kauf-World-ETF.pdf`: 3 Anteile zu 100,00, 5 zu
  110,00 und 7 zu 140,00, ohne Gebühren
- `2025-06-10-Zweitschrift-Kauf-World-ETF.pdf`: die dritte Abrechnung noch einmal, an einem anderen Tag gedruckt
- `2023-06-15-Kauf-ACME-AG.pdf`: 20 Aktien zu 45,00, dazu 4,90 Gebühren
- `2024-01-05-Depotauszug-2023.pdf`, `2025-01-06-Depotauszug-2024.pdf`, `2026-01-05-Depotauszug-2025.pdf`: Bestand und Kurse am
  Ende jedes Jahres
- `2025-03-14-Dividende-ACME-AG.pdf`: 24,00
- `2026-02-16-Split-ACME-AG.pdf`: aus 20 Aktien werden 40
- `2026-05-06-Verkauf-World-ETF.pdf`: 6 Anteile zu 150,00, ohne Gebühren
- `2026-06-10-Verkauf-ACME-AG.pdf`: alle 40 Aktien zu 30,00, mit Gebühren und Steuern
- `girokonto-2026-05.pdf`, `girokonto-2026-06.pdf`: zwei Auszüge des Girokontos

„→“ heißt: Das muss danach zu sehen sein. Alles geschieht als `anna` im Bereich „Familie Muster“. Ein Sprachmodell ist nicht
nötig: Alle diese Dokumente liest ein Parser. „Hochladen“ heißt hier immer: Seite *Eingang*, *Hochladen*. Bis auf das erste
finden die Dokumente ihre Akte selbst.

Bis auf den Gewinn von 2026 hängt keine Zahl davon ab, an welchem Tag nachgespielt wird, solange er nach Juni 2026 liegt. Was
mit 2026 ist, steht beim [Endstand](#endstand).

## 5.1 Die erste Abrechnung

1. `2023-03-01-Kauf-World-ETF.pdf` hochladen.
   → Das Dokument bleibt im Eingang und heißt „Wertpapierkauf World ETF“. Es gehört zu einem Depot, das es noch nicht gibt.
2. Das Dokument auswählen, *Neue Akte* über dem Dokument.
   → Ausgefüllt sind der Name „ING Depot“, *Ist ein Depot* und *Depotnummer* 9990020050.
3. *Name* „Depot“, *Teil von* leer lassen, *Anlegen*.
   → Auf der obersten Ebene gibt es „Depot“ und darin „World ETF“. Das Dokument liegt in beiden: in der Akte, die daraus angelegt
   wurde, und beim Wertpapier.
4. „World ETF“ öffnen.
   → 01.03.2023, Kauf, 3 Stück zu 100,00, Geld -300,00. Nirgends steht „Geld fehlt noch“: Der erste Auszug des Girokontos ist vom
   Dezember 2024, vorher weiß Scriniarius nichts vom Geld. *Offene Punkte*: weiter 3.

## 5.8 Eine Abrechnung fehlt

1. `2023-09-01-Kauf-World-ETF.pdf` hochladen.
   → „World ETF“: 8 Stück. Der Eingang bleibt leer.
2. `2026-01-05-Depotauszug-2025.pdf` hochladen.
   → „World ETF“: 15 Stück, 2.250,00 EUR am 31.12.2025. In Rot steht dort am 31.12.2025 „Abrechnung fehlt“, +7: Der Auszug nennt 15 Stück,
   gekauft sind erst 8.
   → „Depot“: neu ist „ACME AG“ mit 20 Stück. Bei „World ETF“ steht der Hinweis „Abrechnung fehlt“.
   → „ACME AG“: 31.12.2025, „Anfangsbestand“, +20. Von diesen Aktien gibt es noch keine Abrechnung, also fehlt auch keine einzelne.
   → *Offene Punkte*: weiter 3. Was fehlt, steht nur beim Wertpapier.

## 5.2 Drei Käufe und ihr Geld

1. `2025-05-30-Kauf-World-ETF.pdf` hochladen.
   → „World ETF“: drei Käufe, 15 Stück. Die rote Zeile ist von selbst weg.
   → *Offene Punkte*: 2. Die Abbuchung von 980,00 vom 03.06.2025, die seit Ordner 4 wartet, gehört zu diesem dritten Kauf. Die ersten
   beiden liegen vor dem ersten Auszug.
2. „World ETF“, *Gewinn*.
   → „Bestand nach Käufen“: 15 Stück für 1.830,00 EUR, nämlich 3 für 300,00, 5 für 550,00 und 7 für 980,00.
3. „Familienkonto“, *Zahlungen*.
   → Die Abbuchung vom 03.06.2025 steht bei „World ETF“. Der Saldo ist weiter 17.750,71 EUR: Nichts ist doppelt gebucht.

## 5.11 Dieselbe Abrechnung noch einmal

1. `2025-05-30-Kauf-World-ETF.pdf` noch einmal hochladen.
   → „Der Bereich „Familie Muster“ hat diese Datei schon: …“
2. `2025-06-10-Zweitschrift-Kauf-World-ETF.pdf` hochladen: eine andere Datei über denselben Kauf.
   → Sie liegt als zweites Dokument in „World ETF“. Gebucht ist nichts dazu: weiter drei Käufe, 15 Stück, Saldo von
   „Familienkonto“ 17.750,71 EUR, *Offene Punkte* 2.

## 5.4 Ein Jahresauszug fehlt

1. `2024-01-05-Depotauszug-2023.pdf` hochladen, noch nicht den von 2024.
2. „World ETF“, *Gewinn*.
   → 2023: Gewinn 110,00, Rendite 25,4 %. 2024 und 2025 haben keinen Gewinn, sondern den Hinweis „Kein Kurs für das Ende von 2024“.
   Scriniarius schätzt keinen Kurs. „Zusammen“ stehen 420,00 EUR da: Dafür genügt der Kurs vom letzten Jahresende.

## 5.3 Der Gewinn jedes Jahres

1. `2025-01-06-Depotauszug-2024.pdf` hochladen.
2. „World ETF“, *Gewinn*.
   → „Jahr für Jahr“. Wie die Zahlen entstehen, steht im [README](../README.md#das-depot).

   | Jahr | Wert am Anfang | Eingezahlt | Wert am Ende | Gewinn | Rendite |
   | --- | --- | --- | --- | --- | --- |
   | 2023 | 0,00 | 850,00 | 960,00 | 110,00 | 25,4 % |
   | 2024 | 960,00 | 0,00 | 1.080,00 | 120,00 | 12,5 % |
   | 2025 | 1.080,00 | 980,00 | 2.250,00 | 190,00 | 11,5 % |

## 5.7 Eine Dividende

1. `2025-03-14-Dividende-ACME-AG.pdf` hochladen.
   → „ACME AG“: 14.03.2025, Dividende, Geld 24,00. Die Stücke bleiben 20.
   → *Offene Punkte*: 1. Die Gutschrift vom 14.03.2025, die seit Ordner 2 wartet, gehört dazu.
   → „ACME AG“, *Gewinn*: 2025 stehen 24,00 bei *Erträge*, der Gewinn ist 144,00.
2. `2023-06-15-Kauf-ACME-AG.pdf` hochladen. Anna hat die alte Abrechnung doch noch gefunden.
   → „ACME AG“: „Anfangsbestand“ ist weg, statt dessen steht dort der Kauf vom 15.06.2023, 20 Stück zu 45,00, Geld -904,90.
   → *Gewinn*: neu ist 2023 mit 55,10. Die Gebühren von 4,90 sind abgezogen: 960,00 − 904,90.

## 5.9 Ein Aktiensplit

1. `2026-02-16-Split-ACME-AG.pdf` hochladen.
   → „ACME AG“: 16.02.2026, Split, +20, danach 40 Stück. Der Wert bleibt 1.120,00 EUR, der letzte Kurs ist jetzt 28,00.
2. *Gewinn*.
   → „Bestand nach Käufen“: 40 Stück für 904,90 EUR, in einer Zeile vom 15.06.2023. Der Split hat nichts gekostet, und an den Gewinnen
   von 2023 bis 2025 ändert er nichts. Neu ist eine Zeile für 2026, noch ohne Gewinn: Es gibt keinen Kurs aus diesem Jahr. „Zusammen“
   geht bis zum letzten bekannten Kurs, dem vom 31.12.2025.

## 5.5 Ein Teil wird verkauft

1. `2026-05-06-Verkauf-World-ETF.pdf` hochladen.
   → „World ETF“: 06.05.2026, Verkauf, -6, danach 9 Stück, Geld 900,00 und „Geld fehlt noch“: Der Auszug für Mai ist noch nicht da.
2. *Gewinn*.
   → „Verkäufe“: 6 Stück, erlöst 900,00, gekostet 630,00, Gewinn 270,00. Zuerst gehen die ältesten: 3 zu 100,00 und 3 zu 110,00.
   → „Bestand nach Käufen“: 9 Stück für 1.200,00 EUR, nämlich noch 2 von 5 für 220,00 und 7 für 980,00.
3. `girokonto-2026-05.pdf` hochladen.
   → „Familienkonto“: Saldo 19.781,56 EUR. „Geld fehlt noch“ ist weg, *Offene Punkte*: weiter 1.

## 5.6 Verkauf mit Gebühren und Steuern

1. `girokonto-2026-06.pdf` hochladen, dieses Mal vor der Abrechnung.
   → „Familienkonto“: Saldo 22.036,69 EUR. *Offene Punkte*: 2, neu ist die Gutschrift von 1.114,88 für ACME AG vom 12.06.2026.
2. `2026-06-10-Verkauf-ACME-AG.pdf` hochladen.
   → *Offene Punkte*: 1. Der Saldo von „Familienkonto“ bleibt 22.036,69 EUR.
   → „Depot“ enthält „Gebühren“ mit der Summe 14,80 EUR (4,90 und 9,90) und „Steuern“ mit der Summe 75,22 EUR (71,30 und 3,92).
3. Beim Dokument im Eingang unter *Akten* „ACME AG“ anklicken, dann *Gewinn*. Im Baum ist die Akte sonst schon ausgeblendet, davon handelt
   der nächste Fall.
   → „Verkäufe“: 40 Stück, erlöst 1.190,10 (1.200,00 − 9,90), gekostet 904,90, Gewinn 285,20. Die Bank nennt denselben. Die Steuern zählen nicht zum
   Gewinn, sie stehen für sich.

## 5.10 Ein verkauftes Wertpapier

1. „Depot“ öffnen.
   → In der Liste steht nur noch „World ETF“, auch im Baum fehlt „ACME AG“.
2. *Verkaufte anzeigen* über der Liste, *Geschlossene anzeigen* über dem Baum.
   → „ACME AG“ ist wieder da, in der Liste mit 0 Stück und „Verkauft“.
3. „Depot“, *Gewinn*.
   → Die verkauften Aktien zählen weiter mit: 2023 165,10, 2024 160,00 und 2025 334,00.

## Endstand

Hier fängt der nächste Ordner an.

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 0,00 |
| Familienkonto | 22.036,69 |
| Einkommen | -50.000,00 |
| Lebensmittel | 2.956,25 |
| Anschaffungen | 124,89 |
| Bargeld | 155,00 |
| Reparaturen | 834,25 |
| Dach | 1.506,60 |
| Heizung | 357,20 |
| Stadtwerke Musterstadt 4711 | 1.570,00 |
| Ökostrom Musterwind 88120 | 270,00 |
| Garagenhof Musterring | 1.045,00 |
| Beispielbank Baufinanzierung 990088 | -182.370,21 |
| Zinsen | 8.570,21 |
| Musterschutz WG 204 | 1.900,00 |
| Musterschutz ZZ 333 | 1.176,00 |
| Musterschutz PH 118 | 52,00 |
| Erträge | -24,00 |
| Gebühren | 14,80 |
| Steuern | 75,22 |
| Vereinskonto | 535,00 |

Bei den Wertpapieren zählen die Stücke:

| Akte | Stück | Letzter Kurs | Kurs vom | Wert |
| --- | --- | --- | --- | --- |
| ACME AG | 0 | 30,00 | 10.06.2026 | 0,00 |
| World ETF | 9 | 150,00 | 06.05.2026 | 1.350,00 |

| Jahr | Gewinn World ETF | Gewinn ACME AG | Gewinn Depot | Rendite Depot |
| --- | --- | --- | --- | --- |
| 2023 | 110,00 | 55,10 | 165,10 | 17,8 % |
| 2024 | 120,00 | 40,00 | 160,00 | 8,3 % |
| 2025 | 190,00 | 144,00 | 334,00 | 12,6 % |

Der Gewinn von 2026 hängt davon ab, wann man nachsieht:

- Bis Ende 2026 rechnet Scriniarius bis zum letzten bekannten Kurs: „World ETF“ 0,00, „ACME AG“ 70,10, „Depot“ 70,10 mit dem Hinweis
  „Kurse vom 06.05.2026 bis 10.06.2026“. Zusammen sind es seit 2023 729,20.
- Ab 2027 ist das Jahr 2026 vorbei, und ohne den Depotauszug von 2026 kennt Scriniarius den Kurs am Jahresende nicht. „World ETF“ und
  „Depot“ haben dann für 2026 und für die Jahre danach keinen Gewinn, sondern den Hinweis „Kein Kurs für das Ende von
  2026“. „ACME AG“ ist verkauft und braucht keinen Kurs: Dort bleiben es 70,10, nur die Rendite gilt dann für das ganze Jahr.
  „Zusammen“ bleibt überall gleich, denn dafür genügt der letzte bekannte Kurs.

| Offene Punkte | Familie Muster | Verein Muster |
| --- | --- | --- |
| Zahlung ohne Zuordnung | 0 | 3 |
| Kein Parser | 1 | 0 |
| Eingang | 0 | 0 |

Auf *Termine* steht, jeweils als „Zahlung erwartet“:

| Tag | Vertrag | Betrag in EUR |
| --- | --- | --- |
| 02.07.2026 | Beispielbank Baufinanzierung 990088 | 900,00 |
| 07.07.2026 | Ökostrom Musterwind 88120 | 90,00 |
| 10.07.2026 | Musterschutz WG 204 | 100,00 |
| 10.07.2026 | Musterschutz ZZ 333 | 63,00 |
| 16.07.2026 | Garagenhof Musterring | 55,00 |
| 10.01.2027 | Musterschutz PH 118 | 27,00 |

Offen geblieben sind mit Absicht der unbekannte Auszug der Sparbank aus Ordner 2 und die drei Zahlungen des Vereins. Unbezahlt ist weiter
die Rechnung E-2025-311 des Elektrikers. Die Zinsen des Darlehens sind von April bis Juni 2026 berechnet, bis März 2026 gebucht.

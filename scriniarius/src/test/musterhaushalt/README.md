# Musterhaushalt

Ein frei erfundener Haushalt, die Familie Muster. An ihm wird geprüft, was Scriniarius mit Konten und Zahlungen macht:
von Hand nach einem Ablauf und bei jedem Build durch den Test `TestMusterHousehold`, der dieselben Schritte mit
denselben Dateien macht. Nichts davon kommt in die Anwendung oder in das Debian-Paket.

Kein Name, keine Kontonummer und kein Betrag gehört zu wirklichen Personen oder Firmen. Die IBANs haben gültige
Prüfziffern, ihre Bankleitzahlen (`9990 …`) sind erfunden. Nur eine wirkliche Bank wird genannt, siehe
[Die Kontoauszüge](#die-kontoauszüge).

| Ordner | Inhalt |
| --- | --- |
| `1-konten` | Konten, Zahlungen, Aufteilen, Rechnungen: [ablauf.md](1-konten/ablauf.md) |
| `2-bankdokumente` | Kontoauszüge, fehlende und doppelte, exportierte Umsätze, offene Punkte: [ablauf.md](2-bankdokumente/ablauf.md) |
| `3-zuordnung` | Zahlungen zuordnen, Rechnungen und ihre Zahlungen, Bargeld: [ablauf.md](3-zuordnung/ablauf.md) |
| `4-vertraege` | Verträge, Sammelzahlungen, Jahresrechnungen, Darlehen, Termine: [ablauf.md](4-vertraege/ablauf.md) |
| `5-depot` | Wertpapiere: Käufe, Verkäufe, Dividende, Split, der Gewinn jedes Jahres: [ablauf.md](5-depot/ablauf.md) |
| `6-auswertungen` | Was jede Akte in jedem Jahr gekostet hat, ein Steuerjahr, verliehenes Geld: [ablauf.md](6-auswertungen/ablauf.md) |

Jeder Ordner fängt dort an, wo der vorige aufgehört hat. Am Ende seines Ablaufs steht der Endstand.
Der von `6-auswertungen` ist das fertige Archiv der Familie, siehe [Was wo ist](#was-wo-ist).

## Nachspielen

1. Die Anwendung mit einer leeren Datenbank starten. Eine vorhandene Entwicklungsdatenbank liegt in `scriniarius/tmp`;
   den Ordner bei beendeter Anwendung beiseitelegen, nicht löschen.
2. Als `root` anmelden und unter dem Namen oben rechts *Sprache* auf *Deutsch* stellen.
3. `1-konten/ablauf.md` von oben nach unten durchgehen, dann `2-bankdokumente/ablauf.md`, `3-zuordnung/ablauf.md`,
   `4-vertraege/ablauf.md`, `5-depot/ablauf.md` und `6-auswertungen/ablauf.md`. Die Dateien zum Hochladen liegen daneben.

Ein Sprachmodell ist nicht nötig. Ist keines eingerichtet, bleiben die Dokumente *Ausstehend*, und ihr Titel ist der Name
der Datei ohne Datum, zum Beispiel „Rechnung-Dachdecker“. Mit einem Sprachmodell bekommen sie nach kurzer Zeit einen
anderen Titel, eine Art und einen Korrespondenten. Die Zahlungen und Beträge sind in beiden Fällen gleich. Bekannte
Kontoauszüge und alles zum Depot liest immer ein Parser. Nur die Frage an Albert in 6.8 braucht ein Sprachmodell.

## Was wo ist

Für alle, die sich das fertige Archiv ansehen wollen. Als `anna` anmelden, Bereich „Familie Muster“, Seite *Akten*:

| Was | Wo |
| --- | --- |
| Was das Haus in jedem Jahr gekostet hat, mit dem Stand des Darlehens | „Haus“, *Auswertung*. Ein Klick auf eine Zahl zeigt die Zahlungen. |
| Eigene Zahlungen und Unterakten in einer Auswertung | „Haus“ / „Reparaturen“, *Auswertung* |
| Was die Familie am Ende jedes Jahres hatte | „Vermögen“ |
| Ein Bankkonto mit 21 Auszügen | „Vermögen“ / „Familienkonto“ |
| Eine aufgeteilte Zahlung | „Haus“ / „Reparaturen“, 05.10.2024, Baumarkt |
| Eine Rechnung in zwei Akten, bezahlt | „Haus“ / „Dach“ oder „Garten“, *Dokumente*, „Rechnung-D-2025-052“ |
| Eine unbezahlte Rechnung | „Haus“ / „Reparaturen“, *Dokumente*, „Rechnung-E-2025-311“ |
| Verträge, einer davon beendet | „Haus“ / „Strom“ |
| Eine Abbuchung für mehrere Verträge | „Versicherungen“ und die Zahlungen vom 10. jedes Monats in „Familienkonto“ |
| Ein Darlehen mit gebuchten und berechneten Zinsen | „Haus“ / „Beispielbank Baufinanzierung 990088“ und darunter „Zinsen“ |
| Gewinn und Rendite von Wertpapieren | „Depot“, *Gewinn*. Die verkauften Aktien zeigt *Geschlossene anzeigen* über dem Baum. |
| Zahlungen, die für die Steuer noch in einer zweiten Akte liegen | „Steuerjahr 2025“ |
| Verliehenes Geld | „Vermögen“ / „Geliehen an Toni“ |
| Erwartete Zahlungen | Seite *Termine* |
| Ein Dokument, das Scriniarius nicht lesen kann | Seite *Offene Punkte* |
| Ein Bereich ohne Konten | Bereich „Lina Muster“ |

## Die Familie

Anschrift: Musterweg 7, 00000 Musterstadt

| Person | Wer | Anmeldung |
| --- | --- | --- |
| Anna Muster | führt die Konten der Familie, Mitglied im Verein | `anna` |
| Jonas Muster | ihr Mann | keine |
| Lina Muster | die Tochter | keine |
| Toni Beispiel | ein Freund, hat sich 500,00 geliehen | keine |
| Petra Beispiel | Kassenwartin des Vereins, gehört nicht zur Familie | `petra` |

| Bereich | Mitglieder |
| --- | --- |
| Familie Muster | Anna |
| Verein Muster | Anna, Petra |
| Lina Muster, seit `6-auswertungen` | Anna |

## Bankkonten

| Konto | Bank | IBAN |
| --- | --- | --- |
| Girokonto der Familie bis November 2024, von Hand geführt | Musterbank | `DE63 9990 0001 0000 0001 00` |
| Girokonto der Familie ab Dezember 2024, für die Kontoauszüge und das Depot | Beispielbank | `DE17 9990 0002 0000 0002 00` |
| Vereinskonto | Musterbank | `DE68 9990 0003 0000 0003 00` |
| Sparkonto für Lina | Sparbank Nordlicht | `DE22 9990 0004 0000 0004 00` |

Das Depot der Familie bei der Beispielbank hat die Nummer 9990020050.

## Firmen

| Firma | Wofür | IBAN |
| --- | --- | --- |
| Muster AG | Arbeitgeber von Anna | |
| Baumarkt Musterhof | Einkauf | |
| Dachdeckerei Musterziegel GmbH | Dach | `DE03 9990 0009 0000 0004 00` |
| Heizungsbau Musterwarm GmbH | Heizung | `DE19 9990 0009 0000 0005 00` |
| Malerbetrieb Musterpinsel | Garagentor | `DE35 9990 0009 0000 0006 00` |
| Vermessungsbüro Musterpunkt | Vermessung | `DE51 9990 0009 0000 0007 00` |
| Schornsteinfeger Musterruß | Abgasmessung, bar bezahlt | `DE67 9990 0009 0000 0008 00` |
| Elektro Musterstrom | zwei kleine Aufträge | `DE83 9990 0009 0000 0009 00` |
| Supermarkt Musterkorb | Lebensmittel | |
| Versandhaus Musterpaket | Einkauf | |
| Stadtwerke Musterstadt | Strom bis März 2026, Vertrag 4711 | |
| Ökostrom Musterwind GmbH | Strom ab April 2026, Vertrag 88120 | |
| Musterschutz Versicherung AG | Wohngebäude WG 204, Zahnzusatz ZZ 333, Haftpflicht PH 118 | |
| Beispielbank Baufinanzierung | Darlehen 990088 für das Haus | |
| Garagenhof Musterring | Stellplatz 12 | |
| ACME AG | 20 Aktien der Familie, siehe [Das Depot](#das-depot) | |
| Sporthalle Musterstadt | Halle des Vereins | |
| Fahrradladen Musterrad | Einkauf vom Sparkonto | |
| Ferienhaus Musterstrand | Urlaub im Sommer 2026 | |
| Musterschule Musterstadt | Linas Schule | |

## Die Kontoauszüge

Gebucht wird nur, was ein mitgelieferter Parser lesen kann. Deshalb sind die Auszüge und die Dokumente zum Depot der erfundenen
Beispielbank und die Auszüge der Musterbank aufgebaut wie die der ING-DiBa, und Scriniarius nennt als Korrespondenten „ING“ und schlägt Namen wie „ING
Girokonto“ vor; es sind keine Dokumente dieser Bank, und das steht auf jedem.

Die Sparbank Nordlicht steht für eine Bank, die Scriniarius nicht kennt.

## Die Verträge

Alle Beträge in EUR. Die Zahlungen beginnen im Dezember 2024 und gehen bis August 2026.

| Vertrag | Beträge | Fällig |
| --- | --- | --- |
| Musterschutz WG 204, Wohngebäude | 100,00 im Monat | am 10. |
| Musterschutz ZZ 333, Zahnzusatz | 60,00 im Monat, ab Juli 2025 63,00 | am 10. |
| Musterschutz PH 118, Haftpflicht | 25,00 im Jahr, ab 2026 27,00 | am 10. Januar |
| Stadtwerke Musterstadt 4711 | 95,00 im Monat, ab Februar 2026 102,00, Ende am 31.03.2026 | am 5. |
| Ökostrom Musterwind 88120 | 90,00 im Monat ab April 2026 | am 7. |
| Garagenhof Musterring, Stellplatz 12 | 55,00 im Monat, ohne Dokument | Mitte des Monats |
| Beispielbank Baufinanzierung 990088 | 900,00 im Monat | Anfang des Monats |

Die Versicherung bucht ihre Verträge in einer Summe ab. Der Strom 2025 hat 1.200,00 gekostet: 12 Abschläge zu 95,00 und 60,00, die
erst im Januar 2026 gezahlt sind.

Das Darlehen: Restschuld am 31.12.2024 190.000,00, Zinssatz 3 %, ab Januar 2026 3,2 %. Die Zinsen eines Monats sind die Restschuld am
Monatsanfang × Zinssatz ÷ 12, auf Cent gerundet: im Januar 2025 475,00, im ganzen Jahr 5.629,29. Restschuld am 31.12.2025: 184.829,29.
Von Januar bis März 2026 sind es 1.475,37, Restschuld am 31.03.2026: 183.604,66.

## Das Depot

Zwei Wertpapiere. Die ISINs haben gültige Prüfziffern, ihr Länderkürzel `XX` gibt es nicht. Alle Beträge in EUR.

| Wertpapier | ISIN | WKN |
| --- | --- | --- |
| World ETF, ein Fonds | `XX000MUSWLD6` | `MUSWLD` |
| ACME AG, eine Aktie | `XX000MUACME2` | `MUACME` |

| Tag | Wertpapier | Was | Geld | Auf dem Girokonto |
| --- | --- | --- | --- | --- |
| 01.03.2023 | World ETF | Kauf 3 zu 100,00 | -300,00 | vor dem ersten Auszug |
| 15.06.2023 | ACME AG | Kauf 20 zu 45,00, Gebühren 4,90 | -904,90 | vor dem ersten Auszug |
| 01.09.2023 | World ETF | Kauf 5 zu 110,00 | -550,00 | vor dem ersten Auszug |
| 14.03.2025 | ACME AG | Dividende, 20 zu 1,20 ohne Steuern | 24,00 | 14.03.2025 |
| 30.05.2025 | World ETF | Kauf 7 zu 140,00 | -980,00 | 03.06.2025 |
| 16.02.2026 | ACME AG | Split 1:2, 20 Aktien dazu | | |
| 06.05.2026 | World ETF | Verkauf 6 zu 150,00 | 900,00 | 08.05.2026 |
| 10.06.2026 | ACME AG | Verkauf 40 zu 30,00, Gebühren 9,90, Steuern 71,30 und 3,92 | 1.114,88 | 12.06.2026 |

| Kurs am Jahresende | 2023 | 2024 | 2025 |
| --- | --- | --- | --- |
| World ETF | 120,00 | 135,00 | 150,00 |
| ACME AG | 48,00 | 50,00 | 56,00 |

Verkauft werden immer zuerst die ältesten Stücke. World ETF: 6 × 150,00 = 900,00, gekostet haben sie 3 × 100,00 + 3 × 110,00 = 630,00,
Gewinn 270,00. ACME AG: 1.200,00 − 9,90 − 904,90 = 285,20. Die Steuern darauf sind 25 % und davon noch einmal 5,5 %.

### Der Gewinn eines Jahres

Gewinn = Wert am Ende − Wert am Anfang − Eingezahlt + Entnommen + Erträge. Eingezahlt ist, was Käufe mit ihren Gebühren gekostet
haben, entnommen, was Verkäufe nach Gebühren gebracht haben. Steuern zählen nicht.

Rendite = Gewinn ÷ eingesetztes Geld. Eingesetzt sind der Wert am Anfang und jeder Kauf für den Teil des Jahres, den er im Depot war: Tage vom Kauf bis zum
31. Dezember ÷ Tage des Jahres.

| World ETF | Gewinn | Eingesetzt | Rendite |
| --- | --- | --- | --- |
| 2023 | 960,00 − 850,00 = 110,00 | 300,00 × 305/365 + 550,00 × 121/365 = 433,01 | 25,40 % |
| 2024 | 1.080,00 − 960,00 = 120,00 | 960,00 | 12,50 % |
| 2025 | 2.250,00 − 1.080,00 − 980,00 = 190,00 | 1.080,00 + 980,00 × 215/365 = 1.657,26 | 11,46 % |

| ACME AG | Gewinn | Eingesetzt | Rendite |
| --- | --- | --- | --- |
| 2023 | 960,00 − 904,90 = 55,10 | 904,90 × 199/365 = 493,36 | 11,17 % |
| 2024 | 1.000,00 − 960,00 = 40,00 | 960,00 | 4,17 % |
| 2025 | 1.120,00 − 1.000,00 + 24,00 = 144,00 | 1.000,00 | 14,40 % |

| Depot | Gewinn | Eingesetzt | Rendite |
| --- | --- | --- | --- |
| 2023 | 110,00 + 55,10 = 165,10 | 433,01 + 493,36 = 926,37 | 17,82 % |
| 2024 | 120,00 + 40,00 = 160,00 | 1.920,00 | 8,33 % |
| 2025 | 190,00 + 144,00 = 334,00 | 2.080,00 + 577,26 = 2.657,26 | 12,57 % |

2026 reicht, solange das Jahr läuft, nur bis zum letzten bekannten Kurs: World ETF bis zum 06.05.2026, 9 × 150,00 + 900,00 − 2.250,00 =
0,00. ACME AG bis zum Verkauf, 1.190,10 − 1.120,00 = 70,10. Zusammen sind das 729,20: 270,00 und 285,20 aus den Verkäufen, 24,00 Dividende
und 150,00, die 9 Anteile World ETF jetzt mehr wert sind, als sie gekostet haben. Ab 2027 fehlt der Kurs vom Ende des Jahres 2026, siehe
[Endstand](5-depot/ablauf.md#endstand).

## Die Dokumente

Die Dateien schreibt die Klasse `MusterFiles` in `src/test/java`. Was auf den Konten steht, ist in `MusterStatements`, die Briefe zu den
Verträgen sind in `MusterLetters`, die Dokumente zum Depot in `MusterSecurities`. Die `main`-Methode von `MusterFiles`, gestartet im Verzeichnis `scriniarius/`, schreibt alle neu, bei
gleichem Inhalt Byte für Byte gleich. Wer ein Dokument ändern will, ändert es dort. `TestMusterHousehold` schlägt fehl, wenn eine Datei
nicht mehr dazu passt.

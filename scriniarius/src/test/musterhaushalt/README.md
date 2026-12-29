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

Jeder Ordner fängt dort an, wo der vorige aufgehört hat. Am Ende seines Ablaufs steht der Endstand.

## Nachspielen

1. Die Anwendung mit einer leeren Datenbank starten. Eine vorhandene Entwicklungsdatenbank liegt in `scriniarius/tmp`;
   den Ordner bei beendeter Anwendung beiseitelegen, nicht löschen.
2. Als `root` anmelden und unter dem Namen oben rechts *Sprache* auf *Deutsch* stellen.
3. `1-konten/ablauf.md` von oben nach unten durchgehen, dann `2-bankdokumente/ablauf.md`, `3-zuordnung/ablauf.md`
   und `4-vertraege/ablauf.md`. Die Dateien zum Hochladen liegen daneben.

Ein Sprachmodell ist nicht nötig. Ist keines eingerichtet, bleiben die Dokumente *Ausstehend*, und ihr Titel ist der Name
der Datei ohne Datum, zum Beispiel „Rechnung-Dachdecker“. Mit einem Sprachmodell bekommen sie nach kurzer Zeit einen
anderen Titel, eine Art und einen Korrespondenten. Die Zahlungen und Beträge sind in beiden Fällen gleich. Bekannte
Kontoauszüge liest immer ein Parser.

## Die Familie

Anschrift: Musterweg 7, 00000 Musterstadt

| Person | Wer | Anmeldung |
| --- | --- | --- |
| Anna Muster | führt die Konten der Familie, Mitglied im Verein | `anna` |
| Jonas Muster | ihr Mann | keine |
| Lina Muster | die Tochter | keine |
| Petra Beispiel | Kassenwartin des Vereins, gehört nicht zur Familie | `petra` |

| Bereich | Mitglieder |
| --- | --- |
| Familie Muster | Anna |
| Verein Muster | Anna, Petra |

## Bankkonten

| Konto | Bank | IBAN |
| --- | --- | --- |
| Girokonto der Familie bis November 2024, von Hand geführt | Musterbank | `DE63 9990 0001 0000 0001 00` |
| Girokonto der Familie ab Dezember 2024, für die Kontoauszüge | Beispielbank | `DE17 9990 0002 0000 0002 00` |
| Vereinskonto | Musterbank | `DE68 9990 0003 0000 0003 00` |
| Sparkonto für Lina | Sparbank Nordlicht | `DE22 9990 0004 0000 0004 00` |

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
| ACME AG | 20 Aktien der Familie | |
| Sporthalle Musterstadt | Halle des Vereins | |
| Fahrradladen Musterrad | Einkauf vom Sparkonto | |

## Die Kontoauszüge

Gebucht wird nur, was ein mitgelieferter Parser lesen kann. Deshalb sind die Auszüge der erfundenen Beispielbank und der
Musterbank aufgebaut wie die der ING-DiBa, und Scriniarius nennt als Korrespondenten „ING“ und schlägt Namen wie „ING
Girokonto“ vor; es sind keine Dokumente dieser Bank, und das steht auf jedem.

Die Sparbank Nordlicht steht für eine Bank, die Scriniarius nicht kennt.

## Die Verträge

Alle Beträge in EUR. Die Zahlungen beginnen im Dezember 2024 und gehen bis April 2026.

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

## Für die nächsten Ordner

Diese Zahlungen stehen schon auf den Auszügen, sind aber noch ohne Zuordnung. Ihre Dokumente müssen dazu passen. Alle Beträge in EUR.

| Zahlung | Betrag | Wofür |
| --- | --- | --- |
| ACME AG | 24,00 am 14.03.2025 | Dividende, 20 Aktien zu 1,20 ohne Steuern (5.7) |
| World ETF | -980,00 am 03.06.2025 | Kauf von 7 Anteilen zu 140,00 am 30.05.2025, zwei Banktage später abgebucht (5.3) |

Die Käufe von 2023 liegen vor dem ersten Auszug.

Unbezahlt ist noch die Rechnung E-2025-311 von Elektro Musterstrom über 89,25.

Der Auszug für Mai 2026 beginnt mit 17.750,71.

## Die Dokumente

Die Dateien schreibt die Klasse `MusterFiles` in `src/test/java`. Was auf den Konten steht, ist in `MusterStatements`, die Briefe zu den
Verträgen sind in `MusterLetters`. Die `main`-Methode von `MusterFiles`, gestartet im Verzeichnis `scriniarius/`, schreibt alle neu, bei
gleichem Inhalt Byte für Byte gleich. Wer ein Dokument ändern will, ändert es dort. `TestMusterHousehold` schlägt fehl, wenn eine Datei
nicht mehr dazu passt.

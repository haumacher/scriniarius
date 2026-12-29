# Musterhaushalt

Ein frei erfundener Haushalt, die Familie Muster. An ihm wird geprüft, was Scriniarius mit Konten und Zahlungen macht:
von Hand nach einem Ablauf und bei jedem Build durch den Test `TestMusterHousehold`, der dieselben Schritte mit
denselben Dateien macht. Nichts davon kommt in die Anwendung oder in das Debian-Paket.

Kein Name, keine Kontonummer und kein Betrag gehört zu wirklichen Personen oder Firmen. Die IBANs haben gültige
Prüfziffern, ihre Bankleitzahlen (`9990 …`) sind erfunden.

| Ordner | Inhalt |
| --- | --- |
| `1-konten` | Konten, Zahlungen, Aufteilen, Rechnungen: [ablauf.md](1-konten/ablauf.md) |

Jeder Ordner fängt dort an, wo der vorige aufgehört hat. Am Ende seines Ablaufs steht der Endstand.

## Nachspielen

1. Die Anwendung mit einer leeren Datenbank starten. Eine vorhandene Entwicklungsdatenbank liegt in `scriniarius/tmp`;
   den Ordner bei beendeter Anwendung beiseitelegen, nicht löschen.
2. Als `root` anmelden und unter dem Namen oben rechts *Sprache* auf *Deutsch* stellen.
3. `1-konten/ablauf.md` von oben nach unten durchgehen. Die Dateien zum Hochladen liegen daneben.

Ein Sprachmodell ist nicht nötig. Ist keines eingerichtet, bleiben die Dokumente *Ausstehend*, und ihr Titel ist der Name
der Datei ohne Datum, zum Beispiel „Rechnung-Dachdecker“. Mit einem Sprachmodell bekommen sie nach kurzer Zeit einen
anderen Titel, eine Art und einen Korrespondenten. Die Zahlungen und Beträge sind in beiden Fällen gleich.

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

## Firmen

| Firma | Wofür | IBAN |
| --- | --- | --- |
| Muster AG | Arbeitgeber von Anna | |
| Baumarkt Musterhof | Einkauf | |
| Dachdeckerei Musterziegel GmbH | Dach | `DE03 9990 0009 0000 0004 00` |
| Heizungsbau Musterwarm GmbH | Heizung | `DE19 9990 0009 0000 0005 00` |

## Die Dokumente

Die PDF-Dateien schreibt die Klasse `MusterFiles` in `src/test/java`. Ihre `main`-Methode, gestartet im Verzeichnis
`scriniarius/`, schreibt alle neu, bei gleichem Inhalt Byte für Byte gleich. Wer ein Dokument ändern will, ändert es
dort. `TestMusterHousehold` schlägt fehl, wenn eine Datei nicht mehr zu ihr passt.

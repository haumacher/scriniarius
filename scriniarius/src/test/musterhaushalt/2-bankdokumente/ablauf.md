# 2 Bankdokumente

Familie Muster ist im Dezember 2024 mit ihrem Girokonto zur Beispielbank umgezogen. Die Auszüge werden jetzt hochgeladen,
nicht mehr abgetippt. Der Ablauf fängt mit dem Endstand von [1-konten](../1-konten/ablauf.md) an. Vor dem Anfang steht im
[README](../README.md), warum die Auszüge der Beispielbank in Scriniarius den Korrespondenten „ING“ bekommen.

Dokumente:

- `girokonto-2024-12.pdf`, `girokonto-2025-01.pdf`, `girokonto-2025-02.pdf`, `girokonto-2025-03.pdf`: die Auszüge von
  Dezember 2024 bis März 2025
- `girokonto-umsaetze.csv`: die Umsätze vom 01.01. bis zum 14.02.2025, bei der Bank exportiert
- `girokonto-umsaetze-2025-01.xml`: die Umsätze vom Januar 2025 im Format CAMT, das bei allen Banken gleich ist. Die Datei nennt wie viele
  keine Bank, deshalb bekommt das Dokument keinen Korrespondenten
- `girokonto-2025-04-fehlerhaft.pdf`: ein Auszug, dessen Beträge nicht den neuen Saldo ergeben
- `vereinskonto-2025-01.pdf`: ein Auszug des Vereins
- `sparbank-umsaetze.csv`, `sparbank-2025-01.pdf`: Umsätze und Auszug einer Bank, die Scriniarius nicht kennt

„→“ heißt: Das muss danach zu sehen sein. Alles geschieht als `anna`, wenn nichts anderes dabeisteht, oben links ist der
Bereich „Familie Muster“ gewählt. Ein Sprachmodell ist nicht nötig. Ein Auszug, den Scriniarius kennt, ist nach wenigen
Sekunden gelesen, auch wenn die Rechnungen aus dem ersten Ordner noch auf das Sprachmodell warten.

## 2.1 Der erste Auszug

1. Seite *Eingang*, *Hochladen*: `girokonto-2025-01.pdf`.
   → Das Dokument heißt nach kurzer Zeit „Kontoauszug Januar 2025“ und bleibt im *Eingang*.
2. „Kontoauszug Januar 2025“ auswählen.
   → Es gibt noch kein Konto mit der IBAN `DE17 9990 0002 0000 0002 00`. Der Auszug wird gebucht, sobald eines sie bekommt.
3. *Neue Akte*.
   → Ausgefüllt sind schon: *Name* „ING Girokonto“, *Mit Konto*, *Währung* EUR, *Hat einen Saldo* und die *IBAN*.

## 2.2 Das Konto anlegen

1. *Name* „Familienkonto“, *Anlegen*.
   → Der *Eingang* ist leer. In der Navigation steht jetzt *Offene Punkte* mit der Zahl 8.
2. Seite *Akten*, „Familienkonto“, *Zahlungen*.
   → Saldo 3.973,31 EUR. Die Liste hat 8 Zahlungen, und ganz unten steht *Anfangssaldo* mit 2.884,25.

## 2.3 Es fehlt ein Auszug

1. *Eingang*, *Hochladen*: `girokonto-2025-03.pdf`.
   → „Kontoauszug März 2025“ verlässt den Eingang von selbst: Er liegt in „Familienkonto“.
2. *Akten*, „Familienkonto“, *Zahlungen*.
   → Saldo 5.675,66 EUR. Zwischen März und Januar steht in Rot *Auszug fehlt*, 01.02.2025 bis 28.02.2025, mit dem Betrag
   949,50 und dem Saldo 4.922,81. *Offene Punkte*: 18.

## 2.4 Der fehlende Auszug

1. *Eingang*, *Hochladen*: `girokonto-2025-02.pdf`.
   → In „Familienkonto“ ist die rote Zeile weg. An ihrer Stelle stehen die 8 Zahlungen vom Februar. Der Saldo ist weiter
   5.675,66 EUR. *Offene Punkte*: 26.

## 2.5 Derselbe Auszug noch einmal

1. *Eingang*, *Hochladen*: noch einmal `girokonto-2025-01.pdf`.
   → „Der Bereich „Familie Muster“ hat diese Datei schon: Kontoauszug Januar 2025“. Nichts kommt hinzu: weiter 26 offene
   Punkte, Saldo 5.675,66 EUR.

## 2.6 Dieselben Umsätze als Datei

1. *Eingang*, *Hochladen*: `girokonto-umsaetze.csv`.
   → „Kontoumsätze Januar–Februar 2025“ liegt in „Familienkonto“. Weiter 26 offene Punkte, Saldo 5.675,66 EUR: Keine der
   13 Zeilen ist ein zweites Mal gebucht.
2. „Familienkonto“, *Zahlungen*: die Zahlung vom 13.02.2025 an „Geldautomat Musterplatz“ mit einem Doppelklick öffnen.
   → *Angegeben in* nennt beide Dokumente: „Kontoauszug Februar 2025“ und „Kontoumsätze Januar–Februar 2025“.
3. Über der Zahlung auf *Zahlungen* klicken: zurück zur Liste.
4. *Eingang*, *Hochladen*: `girokonto-umsaetze-2025-01.xml`.
   → „Kontoumsätze Januar 2025“ liegt in „Familienkonto“. Wieder ist nichts doppelt: 26 offene Punkte, Saldo 5.675,66 EUR.

## 2.7 Ein älterer Auszug

1. *Eingang*, *Hochladen*: `girokonto-2024-12.pdf`.
   → In „Familienkonto“ steht der *Anfangssaldo* jetzt vor dem Dezember, mit 25,00. Der Saldo ist weiter 5.675,66 EUR.
   *Offene Punkte*: 34.
2. Der erste Eingang, 1.729,80 von „Anna Muster“ am 02.12.2024, ist das Geld vom alten Girokonto. In „Familienkonto“ diese
   Zahlung ankreuzen, *Konto zuordnen*, „Girokonto“, *Zuordnen*.
   → „Girokonto“: eine neue Zeile mit −1.729,80, Saldo 0,00 EUR.
   → „Familienkonto“: weiter 5.675,66 EUR. *Offene Punkte*: 33.

## 2.8 Einen Auszug löschen

1. „Familienkonto“, *Dokumente*: „Kontoauszug Februar 2025“ öffnen, *Mehr*, *Dokument löschen*.
   → Frage: „Dokument „Kontoauszug Februar 2025“ löschen? Es lässt sich wiederherstellen. 3 Zahlungen werden mit gelöscht.
   5 Zahlungen bleiben, weil sie auch in einem anderen Dokument stehen oder von Hand eingetragen sind.“
2. *Ja*. „Familienkonto“, *Zahlungen*.
   → Die 5 Zahlungen bis zum 13.02.2025 sind noch da, denn sie stehen auch in den exportierten Umsätzen, und heißen
   jetzt wie dort: „GELDAUTOMAT MUSTERPLATZ“. Danach steht in Rot
   *Auszug fehlt*, 15.02.2025 bis 28.02.2025, 2.362,90. Der Saldo ist weiter 5.675,66 EUR. *Offene Punkte*: 30.

Wieder in Ordnung bringen:

3. *Eingang*, *Hochladen*: `girokonto-2025-02.pdf`.
   → Die rote Zeile ist weg, *Offene Punkte*: 33.

## 2.9 Eine unbekannte Bank

1. *Akten*, *Neue Akte* „Sparkonto“ auf der obersten Ebene, *Teil von* leer: *Beschreibung* „Sparbank Nordlicht, IBAN
   DE22 9990 0004 0000 0004 00“, ohne Konto.
2. In „Sparkonto“ `sparbank-umsaetze.csv` hochladen.
   → Das Dokument „sparbank-umsaetze“ liegt in der Akte. Gebucht ist nichts.
3. Seite *Offene Punkte*, unter *Art* „Kein Parser“ wählen.
   → „sparbank-umsaetze“ mit den Antworten *Parser schreiben lassen* und *Braucht keinen Parser*.
   Der Punkt bleibt stehen.
4. *Art* wieder leeren.
   → 34 offene Punkte.

## 2.10 Die Summen stimmen nicht

1. *Eingang*, *Hochladen*: `girokonto-2025-04-fehlerhaft.pdf`.
   → „Kontoauszug April 2025“ liegt in „Familienkonto“, aber dort ist keine Zahlung vom April. Saldo weiter 5.675,66 EUR.
2. *Offene Punkte*, 35: „Kontoauszug April 2025“ auswählen.
   → *Auszug nicht gebucht*. Der Grund nennt die beiden Beträge: 7.180,66 ergeben die Zahlungen, 7.080,66 steht als neuer
   Saldo auf dem Auszug.

Wieder in Ordnung bringen: Die Bank soll einen richtigen Auszug schicken.

3. Rechts auf den Namen des Dokuments klicken, *Mehr*, *Dokument löschen*.
   → Es wird sofort gelöscht, ohne Frage, denn es hat keine Zahlungen. *Offene Punkte*: 34.

## 2.11 Im falschen Bereich

Der Auszug des Vereins gerät zu denen der Familie.

1. *Eingang*, *Hochladen*: `vereinskonto-2025-01.pdf`. „Kontoauszug Januar 2025“ auswählen, *Neue Akte*, den Namen „ING
   Vereinskonto“ lassen, *Anlegen*.
   → „ING Vereinskonto“: Saldo 535,00 EUR, 3 Zahlungen und der *Anfangssaldo* 500,00. *Offene Punkte*: 37.
2. Oben links in den Bereich „Verein Muster“ wechseln, „Vereinskonto“ auswählen, *Mehr*, *Akte bearbeiten*, *Bearbeiten*,
   *IBAN* `DE68 9990 0003 0000 0003 00`, *Speichern*, *Schließen*. Zurück zu „Familie Muster“.
3. „ING Vereinskonto“, *Dokumente*: den Auszug öffnen, *Mehr*, *In anderen Bereich verschieben*.
   → „3 Zahlungen werden hier gelöscht. Sie werden im anderen Bereich neu gebucht, sobald dort ein Konto die IBAN des
   Auszugs hat.“
4. *Bereich* „Verein Muster“, *Verschieben*.
   → „ING Vereinskonto“ ist leer. *Offene Punkte*: 34.
   → Im Bereich „Verein Muster“: „Vereinskonto“ mit Saldo 535,00 EUR und denselben 3 Zahlungen, *Offene Punkte*: 3.

Wieder in Ordnung bringen: Der Auszug bleibt beim Verein, wo er hingehört. Die leere Akte wird nicht mehr gebraucht.

5. In „Familie Muster“ „ING Vereinskonto“ auswählen, *Dokumente*, *Mehr*, *Akte löschen*, *Ja*.
   → *Offene Punkte*: 34.

## Endstand

Hier fängt der nächste Ordner an.

| Akte | Betrag in EUR |
| --- | --- |
| Girokonto | 0,00 |
| Familienkonto | 5.675,66 |
| Einkommen | -2.500,00 |
| Anschaffungen | 30,00 |
| Reparaturen | 50,00 |
| Dach | 476,00 |
| Heizung | 214,20 |
| Vereinskonto | 535,00 |

| Offene Punkte | Familie Muster | Verein Muster |
| --- | --- | --- |
| Zahlung ohne Zuordnung | 33 | 3 |
| Kein Parser | 1 | 0 |
| Eingang | 0 | 0 |

In „Familienkonto“ liegen vier Auszüge und zweimal exportierte Umsätze, in „Sparkonto“ die Umsätze der Sparbank. „Haus“ und
„Sparkonto“ haben kein Konto.

## Mit Sprachmodell

Dieser Teil ist freiwillig und braucht ein Sprachmodell. Er hat einen eigenen Bereich, der nächste Ordner beginnt mit ihm
und ohne ihn gleich.

1. Als `root`, *Administration*, *Zugriffskontrolle*, *Bereiche*, *Neuer Bereich*: „Ausprobieren“, *Mitglieder* Anna,
   *Anlegen*.
2. Als `anna` im Bereich „Ausprobieren“, *Eingang*, *Hochladen*: `sparbank-2025-01.pdf`.
   → Das Sprachmodell liest den Auszug und gibt ihm die Art „Auszug“. *Offene Punkte*: 1, *Kein Parser*.
3. Den Punkt auswählen, *Parser schreiben lassen*.
   → Nach einigen Minuten steht da, was der Parser liest: Saldo am Anfang 1.200,00, Saldo am Ende 1.210,05 und
   2 Zahlungen, 50,00 und −39,95. Er wartet auf die Freigabe.
4. Als `root`, *Administration*, *Zugriffskontrolle*, *Parser*: den neuen auswählen, vergleichen, *Freigeben*.
5. Als `anna`, *Eingang*: Der Auszug heißt jetzt „Kontoauszug Januar 2025“. *Neue Akte*, *Name* „Sparbuch“, *Anlegen*.
   → „Sparbuch“: *Anfangssaldo* 1.200,00, 2 Zahlungen, Saldo 1.210,05 EUR.

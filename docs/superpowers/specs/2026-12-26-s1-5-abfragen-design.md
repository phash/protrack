# S1-5: Abfragen, Filter und Volltextsuche – Entwurf

Stand: 2026-12-26. Paket S1-5 der Roadmap (Stufe 1, Größe M, Modul `query` und Oberfläche, Konzept v3 §8 und §3.4, Agenten-Entwurf §7).
Festlegungen stammen von Claude im Auftrag „Pakete durchziehen“ (MR, Auftraggeber, 2026-12-25) und stehen dem
Auftraggeber zur Nachprüfung offen (E-S1-1).

## 1. Zweck

Tickets lassen sich nach ihren Feldern, ihrem Status, ihrem Text und danach finden, wer sie geändert hat. Tabelle, Board,
GANTT und Agenten nutzen später dieselbe Abfrage.

## 2. Ziele

1. Abfragemodell: Baum aus Bedingungen, Sortierung, Seite; als JSON über REST.
2. Übersetzer in parametrisiertes SQL über Leseviews, mit den Rechten in derselben Anweisung.
3. Alle festen Felder, Status, freie Felder aller Datentypen, Änderungen durch Menschen oder Agenten.
4. Volltextsuche über Titel, Beschreibung und Kommentare.
5. Filter-Baukasten und Suchseite in der Oberfläche.

## 3. Nicht-Ziele

- Bearbeiten in der Trefferliste, Spaltenwahl, Ticketseite: S1-6a. Board: S1-6b.
- Gespeicherte und geteilte Filter: mit der Tabelle in S1-6a zu entscheiden. Die Adresse der Suchseite trägt den Filter.
- PQL als Textsprache: nach 1.0. Termine, Sprint, Release als Felder: mit S2.
- Rechte von Tokens: S1-7. Suche in Anhängen: nicht geplant.

## 4. Anti-Ziele

- Eine Abfrage, ihre Zahl, ihre Reihenfolge oder ihre Fehlermeldung verrät ein unsichtbares Ticket, Projekt oder Feld.
- Text aus der Anfrage gelangt in das SQL, statt als Parameter gebunden zu werden.
- Eine teure Abfrage belegt die Datenbank ohne Grenze.
- Die gemessenen Wege aus Stufe 0 (`workitem.list`, `workitem.count`, `board.load`) werden langsamer.

## 5. Regeln

### 5.1 Baum

- Knoten: `{"and": […]}`, `{"or": […]}`, `{"not": …}`, `{"field": …, "op": …, "value": …}`. Eine leere Abfrage liefert alle sichtbaren Tickets.
- Höchstens 5 Ebenen, 50 Bedingungen, 100 Werte je Liste. Ein Text hat höchstens 200 Zeichen.
- E10 (kein `and`, `or`, `not`) betrifft nur Bedingungen an Übergängen, nicht Filter.
- Ein leeres Feld erfüllt nur `empty`. `ne` und `notIn` treffen auch leere Felder, denn „nicht Rot“ meint auch „keine Farbe“. `not` ist
  die genaue Umkehr: Ein Ticket erfüllt entweder die Bedingung oder ihr `not`.

### 5.2 Felder

| Feld | Vergleiche | Wert |
|---|---|---|
| `project`, `type`, `status`, `owner`, `reporter` | `eq`, `ne`, `in`, `notIn`; `owner` auch `empty`, `notEmpty` | ID; bei `owner` und `reporter` auch `me` |
| `statusCategory` | `eq`, `ne`, `in`, `notIn` | `open`, `in_progress`, `done` |
| `number`, `priority` | `eq`, `ne`, `lt`, `le`, `gt`, `ge`, `in`; `priority` auch `empty`, `notEmpty` | Ganzzahl |
| `title` | `contains`, `eq` | Text, ohne Beachtung der Groß- und Kleinschreibung |
| `parent` | `eq`, `empty`, `notEmpty`, `under` | ID; `under` trifft den ganzen Teilbaum ohne die Wurzel |
| `text` | `matches` | Suchtext, siehe 5.4 |
| `changed` | `matches` | siehe 5.3 |
| `custom:<Feld-ID>` | je Datentyp wie oben, Zahl und Datum mit Vergleich, Mehrfachauswahl `hasAny`, `hasAll`, `hasNone` | Wert wie am Ticket |

- Datumsfelder nehmen auch `{"today": n}`: heute plus n Tage in der Zeitzone des Projekts des Tickets, n von -3650 bis 3650.
- Ein unbekanntes Feld, ein fremdes Projektfeld und eine unsichtbare ID eines Elternteils antworten gleich: Das Feld ergibt 400
  `query.fieldUnknown`, die ID trifft nichts.
- Ist ein freies Feld am Typ eines Tickets nicht gebunden, zählt es dort als leer, auch wenn noch ein alter Wert gespeichert ist.

### 5.3 Änderungen

`changed` nennt mindestens eines von `by` (`human`, `agent`, `system`), `principal` (ID oder `me`), `token` (ID), `from`, `to` (Zeitpunkte).
Es trifft Tickets mit mindestens einem Historieneintrag, auf den alle Angaben zugleich passen. „Durch Agenten“ heißt `{"by": "agent"}`.
Anlegen und Kommentare zählen als Änderung, wie sie in der Historie stehen.

### 5.4 Volltext

- Gesucht wird in Titel, Beschreibung und nicht gelöschten Kommentaren. Alle Wörter müssen in derselben Quelle vorkommen; `"…"` sucht die
  Wortfolge, `-wort` schließt aus.
- Wörter werden auf Deutsch zurückgeführt und zusätzlich unverändert gesucht; so trifft „Fehler“ auch „Fehlern“ und ein Kürzel sich selbst.
- Eine Eingabe der Form `KEY-12` trifft zusätzlich genau dieses Ticket, wenn es sichtbar ist.
- Ein Suchtext ohne verwertbares Wort ergibt 400 `query.textEmpty`.

### 5.5 Sortierung und Seiten

- Sortierbar: `number`, `title`, `priority`, `statusCategory`, je auf- und absteigend, höchstens 3; dazu `relevance`, nur mit `text` und nur
  allein. Leere Werte stehen immer am Ende. Projektschlüssel und Nummer entscheiden zuletzt; die Reihenfolge ist immer eindeutig.
- Seiten über einen Cursor, 1 bis 200 Zeilen, Vorgabe 50. Der Cursor gilt nur für dieselbe Abfrage und denselben Nutzer nicht als Recht:
  Die Rechte prüft jede Seite neu. Ein fremder oder veränderter Cursor ergibt 400 `query.cursorInvalid`.
- Die Zahl der Treffer wird nur auf Wunsch ermittelt und endet bei 10 000 („mehr als“).

### 5.6 Grenzen

Jede Abfrage hat 5 Sekunden (`SET LOCAL statement_timeout`), danach 422 `query.tooSlow`. Je Nutzer laufen höchstens 3 Abfragen zugleich, sonst
429 `query.tooMany`.

## 6. Umsetzung

### 6.1 Module

- `query` übersetzt und liest, wie bisher nur über Views. `WorkItemQueries` aus Stufe 0 bleibt unverändert (Messweg).
- `workitem` liefert neue Views `v_workitem_activity_v1`, `v_workitem_comment_search_v1`, `v_workitem_search_v1`, `v_workitem_field_v1`,
  `v_workitem_field_binding_v1`. Vorhandene Views ändern sich nicht. Freie Felder werden für die Prüfung über `workitem.Fields` gelesen.

### 6.2 Volltext in der Datenbank

- Eigene Tabelle `work_item_search` (Ticket, Projekt, `tsvector`), gefüllt durch einen Trigger beim Anlegen und beim Ändern von Titel oder
  Beschreibung. Eine Spalte an `work_item` würde jede Zeile der gemessenen Wege vergrößern. Kommentare tragen den `tsvector` als
  berechnete Spalte.
- Je ein GIN-Index. `V0027` füllt vorhandene Tickets nach.
- Titel wiegt mehr als Beschreibung, diese mehr als Kommentare. `relevance` ist `ts_rank`, auf 6 Stellen gerundet.

### 6.3 SQL

- Feld, Vergleich und Sortierung wählen feste SQL-Stücke aus; Werte sind immer Parameter. Kein Teil der Anfrage wird in SQL eingesetzt, auch
  keine Feld-ID.
- Jede Bedingung ergibt wahr oder falsch, nie unbekannt (`IS TRUE`), damit `not` genau umkehrt.
- Die Rechtebedingung steht als `AND` außen um den ganzen Baum, nie in einem Zweig von `or`.
- `changed` und Kommentare sind `EXISTS` auf dem Ticket der äußeren Zeile.

### 6.4 HTTP

- `POST /api/v1/work-items/query` über alle sichtbaren Projekte, `POST /api/v1/projects/{key}/work-items/query` in einem Projekt; Körper
  `{where?, sort?, limit?, after?, count?}`. Antwort: Zeilen mit Projektschlüssel, Nummer, Titel, Typ, Status (ID, Name, Kategorie), Priorität,
  Verantwortlichem, dazu `next` und auf Wunsch `count` mit `more`.
- `GET …/query-fields` je Projekt und projektübergreifend: Felder mit Datentyp, Vergleichen und Auswahl; Grundlage des Baukastens. Projektübergreifend
  nur feste und globale Felder.
- Fehler im Baum: 400 `query.invalid` mit dem Pfad des Knotens (`where.and[2].value`) und der Art.

### 6.5 Oberfläche

- Seite „Suche“, erreichbar über die Navigation und je Projekt: Suchfeld, Filter-Baukasten, Sortierung, Trefferliste mit „Weitere laden“. Treffer
  sind nur zu lesen; die Ticketseite folgt mit S1-6a.
- Baukasten: Zeilen aus Feld, Vergleich und Wert, verbunden mit „alle“ oder „eine davon“, eine Ebene Gruppen. Ein tieferer Baum aus der Adresse
  wird als Text gezeigt und unverändert gesendet. Schnellfilter: „Mir zugewiesen“, „Offen“, „Durch Agenten geändert“.
- Der Filter steht in der Adresse, sodass Zurück, Neuladen und Teilen funktionieren.

## 7. Prüfung

- Übersetzer gegen ein einfaches Modell in Kotlin: zufällige Bäume über zufällige Tickets liefern dieselbe Menge, mit und ohne `not`.
- Rechte: dieselben zufälligen Abfragen für Nutzer mit verschiedener Sicht; Treffer, Zahl und Seiten enthalten nie ein unsichtbares Ticket, und
  ein unsichtbares Ticket ändert keine Antwort.
- Angriffe: SQL in jedem Textwert, Feldnamen, Cursor, Suchtext; tiefe, breite und doppelte Knoten.
- Seiten vollständig und ohne Doppelte bei gleichen Sortierwerten und leeren Feldern.
- Planform: Ausgewählte Abfragen nutzen auf der großen Testmenge ihre Indizes; die Planform-Tests aus Stufe 0 bleiben unverändert grün.
- Laufzeit: Volltext und `changed` auf dem Messdatensatz `ci-small` und in einer Probe mit 100 000 Tickets.
- Rauchtest über REST und Suchseite im Browser gegen einen echten Server.

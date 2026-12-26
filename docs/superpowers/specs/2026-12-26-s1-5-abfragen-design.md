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
- Sortieren nach freien Feldern: mit der Tabelle in S1-6a. PQL als Textsprache: nach 1.0. Termine, Sprint, Release als Felder: mit S2.
- Rechte von Tokens: S1-7. Suche in Anhängen: nicht geplant.

## 4. Anti-Ziele

- Eine Abfrage, ihre Zahl, ihre Reihenfolge oder ihre Fehlermeldung verrät ein unsichtbares Ticket, Projekt oder Feld.
- Text aus der Anfrage gelangt in das SQL, statt als Parameter gebunden zu werden.
- Eine teure Abfrage belegt die Datenbank ohne Grenze.
- Die gemessenen Wege aus Stufe 0, lesend und schreibend, werden spürbar langsamer.
- Der Volltext verhindert das Speichern eines Tickets oder Kommentars.

## 5. Regeln

### 5.1 Baum

- Knoten: `{"and": […]}`, `{"or": […]}`, `{"not": …}`, `{"field": …, "op": …, "value": …}`. Eine leere Abfrage liefert alle sichtbaren Tickets.
- Höchstens 5 Ebenen, 50 Bedingungen, 100 Werte je Liste, höchstens 5 Bedingungen `text` und `changed` zusammen. Ein Text hat höchstens 200 Zeichen.
- Eine Bedingung zählt als Ebene. Leere Gruppen, leere Listen und leere Texte sind Fehler. Eine Sortierung ist `{"field": …, "direction": "asc"}`,
  Vorgabe `asc`, bei `relevance` `desc`. Ein Cursor hat höchstens 4 000 Zeichen.
- E10 (kein `and`, `or`, `not`) betrifft nur Bedingungen an Übergängen, nicht Filter.
- Ein leeres Feld erfüllt `empty`, `ne`, `notIn` und `hasNone`, sonst nichts, denn „nicht Rot“ meint auch „keine Farbe“. Der Baukasten
  sagt das („ist nicht (oder leer)“). `not` ist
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
| `custom:<Feld-ID>` | nach Datentyp, siehe unten; immer auch `empty`, `notEmpty` | Wert wie am Ticket |

| Datentyp des freien Felds | Vergleiche |
|---|---|
| Text | `eq`, `contains` |
| Ja/Nein | `eq`, `ne` |
| Auswahl, Benutzer | `eq`, `ne`, `in`, `notIn`; Benutzer auch `me` |
| Mehrfachauswahl | `hasAny`, `hasAll`, `hasNone` |
| Zahl, Datum | `eq`, `ne`, `in`, `lt`, `le`, `gt`, `ge` |

- `lt`, `le`, `gt`, `ge` und `contains` auf freien Feldern gibt es nur im Projektpfad (Konzept 4.3); sonst 400 `operatorNotAllowed`. Als
  Obergrenze der Treffer gelten Zeitgrenze, Seitengröße und Zählgrenze.
- Text vergleicht ohne Groß- und Kleinschreibung; `%` und `_` haben keine Sonderbedeutung.
- `under` vergleicht Pfad und Projekt. Die Wurzel zählt bei `under` und `parent eq` nur, wenn der Nutzer sie sieht.

- Datumsfelder nehmen auch `{"today": n}`: heute plus n Tage in der Zeitzone des Projekts des Tickets, n von -3650 bis 3650. Den Tag
  berechnet Kotlin je Projekt und bindet ihn; PostgreSQL kennt nicht jede Zeitzone, die ein Projekt tragen darf.
- Ein unbekanntes Feld, ein fremdes Projektfeld und eine unsichtbare ID eines Elternteils antworten gleich: Das Feld ergibt 400
  `query.fieldUnknown`, die ID trifft nichts.
- Ist ein freies Feld am Typ eines Tickets nicht gebunden, zählt es dort als leer, auch wenn noch ein alter Wert gespeichert ist.

### 5.3 Änderungen

`changed` nennt mindestens eines von `by` (`human`, `agent`, `system`), `principal` (ID oder `me`), `token` (ID), `from`, `to` (Zeitpunkte).
`from` gehört dazu, `to`
nicht; beide nennen den Abstand zu UTC, Jahr 1 bis 9999, `from` vor `to`. Es trifft Tickets mit mindestens einem Historieneintrag, auf den alle Angaben zugleich passen. „Durch Agenten“ heißt `{"by": "agent"}`.
Anlegen und Kommentare zählen als Änderung, wie sie in der Historie stehen, ebenso Folgeänderungen: Wer einen
Baum umhängt, hat alle Tickets darin geändert.

### 5.4 Volltext

- Gesucht wird in Titel, Beschreibung und nicht gelöschten Kommentaren. Alle Wörter müssen in derselben Quelle vorkommen; `"…"` sucht die
  Wortfolge, `-wort` schließt aus.
- Wörter werden auf den deutschen Wortstamm zurückgeführt; Füllwörter bleiben suchbar. So trifft „Fehler“ auch „Fehlern“, und „wer ist das“
  bleibt eine Wortfolge.
- Ein Ausschluss gilt je Quelle: `fehler -login` trifft ein Ticket mit „login“ im Titel, wenn ein Kommentar nur „fehler“ enthält. Das Suchfeld
  erklärt es. Gesucht wird im Markdown-Text; ein Dateipfad ist ein Wort. Eine eingefügte
  Adresse (`https://…`) wird als Wortfolge gesucht.
- Eine Eingabe der Form `KEY-12` trifft zusätzlich genau dieses Ticket, wenn es sichtbar ist.
- Ein Suchtext ohne Wort oder nur aus Ausschlüssen ergibt 400 `query.textEmpty`; bei `or` braucht jede Seite ein gesuchtes Wort.

### 5.5 Sortierung und Seiten

- Sortierbar: `number`, `title`, `priority`, `statusCategory`, je auf- und absteigend, höchstens 3; dazu `relevance`, nur
  allein und nur, wenn die Abfrage genau eine Bedingung `text` hat und diese nicht unter `or` oder `not` steht. Es zählt der höchste Rang
  aus Titel/Beschreibung und Kommentaren; das über `KEY-12` gefundene Ticket steht zuerst. Leere Werte stehen immer am Ende. Zuletzt
  entscheiden Projektschlüssel und Nummer, im Projektpfad nur die Nummer; die Reihenfolge ist immer eindeutig.
- Seiten über einen Cursor, 1 bis 200 Zeilen, Vorgabe 50. Er trägt die Sortierwerte der letzten Zeile und eine
  Prüfsumme aus Bedingung, Sortierung und Geltungsbereich; passt sie nicht oder ist er unlesbar, folgt 400 `query.cursorInvalid`. Er ist
  nicht signiert, denn er gibt keine Rechte: Die prüft jede Seite neu.
- Die Zahl der Treffer wird nur auf Wunsch ermittelt und endet bei 10 000 („mehr als“).

### 5.6 Grenzen

Eine Anfrage hat zusammen 5 Sekunden für Zeilen und Zahl (`SET LOCAL statement_timeout`), danach 422 `query.tooSlow`. Je Konto laufen höchstens 3
Abfragen zugleich, je Server höchstens halb so viele, wie der Pool Verbindungen hat; wer nach 1 Sekunde keinen Platz hat, bekommt 429
`query.tooMany`. Beide Plätze sind vor der Transaktion belegt und werden immer wieder frei.
Das gilt ebenso für `query-fields` und `query-people`.

## 6. Umsetzung

### 6.1 Module

- `query` übersetzt und liest, wie bisher nur über Views. `WorkItemQueries` aus Stufe 0 bleibt unverändert (Messweg).
- `workitem` liefert neue Views `v_workitem_activity_v1`, `v_workitem_comment_search_v1`, `v_workitem_search_v1`,
  `v_workitem_field_binding_v1` und `v_workitem_type_v2` (mit Name, Projekt), `workflow` liefert
  `v_workflow_status_v1` (mit Name, Definition, Projekt). Vorhandene Views ändern sich nicht. Freie Felder werden für die Prüfung über `workitem.Fields` gelesen.

### 6.2 Volltext in der Datenbank

- Eigene Tabelle `work_item_search` (Ticket, Projekt, `tsvector`), gefüllt durch Trigger beim Anlegen und nur, wenn sich Titel oder Beschreibung
  wirklich ändern. Eine Spalte an `work_item` würde jede Zeile der gemessenen Wege vergrößern. Für Kommentare gilt
  dasselbe Vorgehen.
- Eigene Suchkonfiguration `protrack_german`: deutscher Wortstamm ohne Füllwortliste.
- Überschreitet ein Text die Grenze eines `tsvector` (1 MB), nimmt der Trigger Titel und die ersten 20 000 Zeichen.
- Der Textzerleger von PostgreSQL braucht für manche Texte quadratische Zeit (100 000 Zeichen `a_a_a…`: 69 s). Der Trigger teilt deshalb Folgen
  ab 200 Zeichen ohne Leerraum, möglichst am letzten Satzzeichen davor, sonst nach 250 Zeichen, trennt Satzzeichen am Wortende ab und liest `<` als Leerraum. Sonst verwirft der Zerleger auch Text in spitzen Klammern und alles nach einem
  nicht geschlossenen `<script>`.
- Je ein GIN-Index, dazu ein Teilindex auf `activity` für Einträge von Agenten. `V0027` füllt vorhandene Tickets nach.
- Titel wiegt mehr als Beschreibung, diese mehr als Kommentare. `relevance` ist `ts_rank`, auf 6 Stellen gerundet.

### 6.3 SQL

- Feld, Vergleich und Sortierung wählen feste SQL-Stücke aus; Werte sind immer Parameter. Kein Teil der Anfrage wird in SQL eingesetzt, auch
  keine Feld-ID.
- Bedingungen stehen ohne Zusatz, damit Indizes wirken. Nur `not` wird zu `(…) IS NOT TRUE`, `ne` zu `IS DISTINCT FROM`; so kehrt `not` genau um.
- Die Rechtebedingung steht als `AND` außen um den ganzen Baum, nie in einem Zweig von `or`. Projektübergreifend
  grenzt zusätzlich die Liste der sichtbaren Projekte aus derselben Transaktion ein; sie ersetzt die Rechtebedingung nicht. Ohne sie liest
  PostgreSQL auch fremde Projekte, und die Dauer hängt von deren Größe ab.
- `text` liest die Vereinigung der Quellen vorab, eingegrenzt auf das Projekt oder die sichtbaren Projekte, sonst hinge die Dauer an fremden
  Tickets. Bis 5 000 Treffer stehen sie als Liste von IDs in Seite und Zahl, mehr als Hash-Unterabfrage. So trägt der Plan auch, wenn
  PostgreSQL ein neues Projekt noch nicht in der Statistik hat; dazu erneuert Autovacuum die Statistik der vier Tabellen früher.
  `changed` ist `EXISTS` oder `IN`, je nach Planform.
- Felder, Zeilen und Zahl liest eine Transaktion `READ ONLY, REPEATABLE READ`. Zahlen werden als `jsonb` verglichen, nicht umgewandelt.
- Keine serverseitig vorbereitete Anweisung, wie bei `board.load` (ADR 0008). Der Übersetzer liefert Bedingung und Hauptabfrage getrennt, damit das
  Board (S1-6b) den Baum wiederverwenden kann.
- Agenten und System weist `WorkItemSearch` bis S1-7 ab.

### 6.4 HTTP

- `POST /api/v1/work-items/query` über alle sichtbaren Projekte, `POST /api/v1/projects/{key}/work-items/query` in einem Projekt; Körper
  `{where?, sort?, limit?, after?, count?}`. Antwort: Zeilen mit ID, Projektschlüssel, Nummer, Titel, Typ (ID, Name), sichtbarem Elternteil, Status (ID, Name, Kategorie), Priorität,
  Verantwortlichem, dazu `next` und auf Wunsch `count` mit `more`.
- `GET …/query-fields` je Projekt und projektübergreifend: Felder mit Datentyp, Vergleichen und Auswahl; Grundlage des Baukastens. Projektübergreifend
  nur feste und globale Felder, aber Status und Typen aus allen sichtbaren Projekten, mit Name von Workflow und Projekt.
- `GET …/query-people?text=` je Projekt und projektübergreifend: ID und Anzeigename der Konten, die das Projekt ansehen dürfen, höchstens 50; Grundlage
  für Konten im Baukasten. Gesperrte Konten erscheinen mit, denn Tickets tragen sie weiter.
- Fehler im Baum: 400 `query.invalid` mit dem Pfad des Knotens (`where.and[2].value`) und der Art. Alle Fehler einer Bedingung nennen ihren Pfad.

### 6.5 Oberfläche

- Seite „Suche“, erreichbar über die Navigation und je Projekt: Suchfeld, Filter-Baukasten, Sortierung, Trefferliste mit „Weitere laden“. Treffer
  sind nur zu lesen; die Ticketseite folgt mit S1-6a.
- Baukasten: Zeilen aus Feld, Vergleich und Wert, verbunden mit „alle“ oder „eine davon“, eine Ebene Gruppen. Ein tieferer Baum aus der Adresse
  wird als Text gezeigt und unverändert gesendet. Schnellfilter: „Mir zugewiesen“, „Nicht erledigt“ (offen und in
  Arbeit), „Durch Agenten geändert“.
- Ohne eigene Wahl sortiert die Seite „Automatisch“: nach Relevanz, wo 5.5 das erlaubt, sonst nach Projekt und Nummer.
- Gleichnamige Status und Typen mehrerer Workflows oder Projekte sind eine Wahl; gesendet werden alle IDs.
- Der Filter steht in der Adresse hinter `#`, sodass Zurück, Neuladen und Teilen funktionieren und Suchtexte nicht in Protokollen landen. Über
  6 000 Zeichen bleibt er nur im Verlauf des Browsers, mit Hinweis.

## 7. Prüfung

- Übersetzer gegen ein einfaches Modell in Kotlin: zufällige Bäume über zufällige Tickets liefern dieselbe Menge, mit und ohne `not`.
- Rechte: dieselben zufälligen Abfragen für Nutzer mit verschiedener Sicht; Treffer, Zahl und Seiten enthalten nie ein unsichtbares Ticket, und
  ein unsichtbares Ticket ändert keine Antwort.
- Angriffe: SQL in jedem Textwert, Feldnamen, Cursor, Suchtext; tiefe, breite und doppelte Knoten.
- Seiten vollständig und ohne Doppelte bei gleichen Sortierwerten und leeren Feldern.
- Planform: Ausgewählte Abfragen nutzen auf der großen Testmenge ihre Indizes; die Planform-Tests aus Stufe 0 bleiben unverändert grün.
- Laufzeit: Volltext und `changed` auf dem Messdatensatz `ci-small` und in einer Probe mit 100 000 Tickets.
- Rauchtest über REST und Suchseite im Browser gegen einen echten Server.

## 8. Hinweise für spätere Pakete

- S1-6a: Revisionen von Inhalt und Ablauf je Zeile, Sortieren nach freien Feldern, gespeicherte Filter.
- S1-7: Abfragen durch Tokens mit Zuschnitt und Agentengrenze, Plätze je Token; `POST …/query` schreibt nicht und braucht keinen
  Idempotenzschlüssel. „Durch Agent X“ braucht den Namen des Tokens. Vorher trifft „Durch Agenten geändert“ nichts.
- Betrieb: Nach einem Wechsel der Hauptversion von PostgreSQL ist der Volltext neu zu füllen.
- Vor S1-7: Kein Endpunkt begrenzt die Größe eines JSON-Körpers (steht schon als offener Punkt nach S1-2b in der Roadmap).
- Betrieb: Während V0027 warten Schreibzugriffe auf Tickets und Kommentare (3,5 bis 8,8 s bei 100 000 Tickets).
- Beobachten: Die erste Suche nach Relevanz über rund 95 000 Tickets braucht bei kaltem Speicher 3,7 s und kann unter Last die Zeitgrenze
  erreichen. Die Oberfläche sortiert
  Textsuchen von selbst nach Relevanz und liest dafür alle Treffer, auch neben einem engen Filter. Mit den Performance-Gates (E-G3-16) auf manuelcachyPC zu messen.

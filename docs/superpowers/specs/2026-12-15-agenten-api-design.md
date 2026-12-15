# Entwurf: Agenten-API – lokale KI-Agenten arbeiten im Auftrag von Entwicklern

Stand: 2026-12-15 · Status: Entwurf zur Freigabe durch MR (Auftraggeber)
Bezug: Konzept v3 §9 (Benutzer, Gruppen, Rechte), §10.1 (API), §10.2 (Plugin-Modell); Roadmap Stufe 1 (S1-7)

## 1. Anlass und Absicht

Der Auftraggeber fordert für ProTrack eine starke API, über die KI-Agenten arbeiten können
(Anforderung vom 2026-12-15). Die Agenten laufen auf den PCs der Entwickler, etwa Claude Code im
Repository. Sie brauchen ProTrack, um Informationen untereinander und mit den Menschen im Team
auszutauschen: Sie lesen Tickets, Kommentare und Zusammenhänge und dokumentieren ihre Ergebnisse dort.
ProTrack wird damit zum gemeinsamen Gedächtnis von Menschen und Agenten.

Feingranulare Berechtigungen sind der Kern der Anforderung. Ein Entwickler soll seinem Agenten genau so
viel erlauben können, wie die Aufgabe braucht, und das Projekt soll festlegen können, ob und wie weit
Agenten überhaupt zugelassen sind.

## 2. Ziele, Nicht-Ziele, Anti-Ziele

**Ziele**

- Ein lokaler Agent handelt **im Auftrag** eines Entwicklers. Er liest und schreibt über dieselbe
  `/api/v1` wie Oberfläche und Integrationen.
- Der Entwickler legt einen Agent-Token an und schneidet ihn auf Projekte und Aktionen zu.
- Der Projektverwalter legt je Projekt fest, ob Agenten zugelassen sind und in welchem Umfang.
- Jede Änderung durch einen Agenten ist im Verlauf als „Agent X im Auftrag von Y“ erkennbar und
  filterbar.
- ProTrack liefert einen MCP-Server mit, damit verbreitete Agenten-Werkzeuge ohne eigene Anbindung
  arbeiten können.

**Nicht-Ziele (jetzt)**

- Autonome Agenten mit eigener Identität, die ohne Auftrag eines Menschen handeln. Sie kommen später;
  das Rechtemodell muss sie aufnehmen können, ohne umgebaut zu werden (Abschnitt 6.6).
- Ein eigener Wissensspeicher für Agenten (strukturierte Befunde, Entscheidungen, Kontext mit Quelle).
  Er wird zusammen mit der Anforderungsanalyse entworfen, die ebenfalls strukturiertes Wissen erzeugt.
- Die Anforderungsanalyse selbst. Sie ist eine Erweiterung des Umfangs gegenüber Konzept v3 und wird
  als eigenes Thema nach diesem Entwurf behandelt.
- Eine eigene, auf Agenten zugeschnittene Fassade neben `/api/v1`.

**Anti-Ziele (wäre ein Fehlschlag, auch wenn es technisch funktioniert)**

- Ein Agent sieht oder ändert etwas, das sein Entwickler nicht sehen oder ändern darf.
- Ein Agent umgeht die Schutzregeln über einen uneingeschränkten Token seines Entwicklers.
- Ein Agent gibt etwas frei, veröffentlicht ein Release oder deployt einen Workflow. Freigaben und
  Deploys bleiben bei Menschen.
- Rechteprüfung an zwei Stellen (API und MCP-Server), die auseinanderlaufen können.
- Agenten-Beiträge, die im Verlauf nicht von menschlichen Beiträgen zu unterscheiden sind.

## 3. Rahmenbedingungen

- **Strikte Roadmap:** Stufe 0 läuft noch (G3 nach Entscheidung E-G3-16 zurückgestellt). Dieser
  Entwurf ergänzt Konzept und Roadmap; Code entsteht erst in Stufe 1.
- **Eine API:** Konzept v3 §10.1 – die Oberfläche nutzt ausschließlich `/api/v1`; persönliche Tokens
  und OAuth2 für Integrationen; `If-Match` und Idempotenzschlüssel wie in §3.3.
- **Rechte in SQL:** Konzept v3 §9 – Benutzer → Gruppen → Projektrollen → Berechtigungen;
  `security_level_id` und die Rechteprüfung in SQL ab Stufe 1, vor Sortierung, Paginierung und
  Aggregation.
- **Bestehendes Muster:** Konzept v3 §10.2 – ein Plugin-Aufruf gilt nur in der Schnittmenge aus
  Plugin-Rechten und Rechten des handelnden Benutzers. Agent-Tokens folgen demselben Muster.
- **Kein Dauerdienst** zusätzlich in Stufe S und M (Konzept v3 §10.3). Der MCP-Server läuft deshalb
  auf dem Entwickler-PC, nicht auf dem ProTrack-Server.

## 4. Betrachtete Ansätze

| Ansatz | Kern | Vorteil | Nachteil |
|---|---|---|---|
| **A – Agent-Tokens in `/api/v1`, dünner MCP-Server** | Neuer Token-Typ „Agent im Auftrag“ mit Zuschnitt, Projektschalter im Rechteschema, Auftraggeber im Verlauf; MCP-Server übersetzt Werkzeuge auf REST-Aufrufe | eine Stelle für Rechte, Idempotenz, `If-Match`; nutzbar auch ohne MCP (Skripte, CI, später autonome Agenten) | Agenten brauchen mehrere Aufrufe, um Kontext zu sammeln |
| B – eigene Agenten-Fassade | Modul mit groben Endpunkten („Arbeitskontext zu Ticket X“) | wenige Aufrufe, wenig Tokens für den Agenten | zweite API-Oberfläche, doppelte Rechteprüfung, Driftgefahr |
| C – nur MCP | MCP-Server mit eigener Logik, keine Erweiterung von `/api/v1` | schnell sichtbar | nur für MCP-fähige Werkzeuge; Rechteprüfung im MCP-Server widerspricht dem Grundsatz |

**Gewählt: A** (MR, Auftraggeber, 2026-12-15; Zusage im Chat, eingetragen durch Claude). Den Vorteil
von B holt A später durch lesende Sammelabfragen in derselben API nach, etwa
`GET /api/v1/work-items/{id}?include=comments,links,children`, nicht durch eine eigene Fassade.

## 5. Was Agenten schreiben

Agenten schreiben nur in Objekte, die es ohnehin gibt (Entscheidung des Auftraggebers, Variante A im
Gespräch):

- Kommentare an Tickets,
- Felder (feste und freie) im Rahmen der Rechte und Feldvalidierung,
- Links zwischen Tickets,
- Anhänge (ab S1-10),
- neue Tickets,
- Transitionen, soweit der Workflow sie dem Entwickler erlaubt und der Token sie enthält.

Ein neues Datenmodell für Agentenwissen entsteht nicht. Menschen sehen alles dort, wo sie ohnehin
arbeiten: Ticketseite, Board, Tabelle, Verlauf.

## 6. Rechtemodell

### 6.1 Grundregel

Ein Agent-Aufruf ist erlaubt, wenn er in **allen drei** Mengen liegt:

```
wirksam = Rechte des Entwicklers  ∩  Zuschnitt des Tokens  ∩  Agentengrenze des Projekts
          (Projektrollen, §9)        (6.2)                     (6.3)
```

Abzüglich der harten Sperre (6.4). Die Prüfung läuft an derselben Stelle und in derselben SQL wie für
den Entwickler selbst; der Token fügt nur Einschränkungen hinzu, nie Rechte.

### 6.2 Agent-Token (vom Entwickler angelegt)

**Ersetzt die persönlichen Tokens** aus Konzept v3 §10.1 (Entscheidung des Auftraggebers, 2026-12-15;
Zusage im Chat, eingetragen durch Claude). Jeder Zugang außer der Anmelde-Sitzung der Oberfläche,
OAuth2-Integrationen und Plugins ist ein zugeschnittener Token „im Auftrag“. Auch ein eigenes Skript
erhält einen solchen Token mit Namen und erscheint im Verlauf als „Skript X im Auftrag von Y“. Damit
lassen sich Projektgrenze und harte Sperre nicht umgehen, indem man einem Agenten einen
uneingeschränkten Token gibt. Freigaben, Deploys und Verwaltung laufen nur über die Oberfläche,
OAuth2-Integrationen und Plugins.

Die Bezeichnung in der Oberfläche lautet „Zugangstoken“; ob er einen Agenten oder ein Skript bedient,
ändert am Modell nichts.

- **Name** des Agenten, frei wählbar (z. B. „Claude Code auf Laptop“); erscheint im Verlauf.
- **Projekte:** Liste oder „alle Projekte, in denen ich Mitglied bin“. „Alle“ wird beim Aufruf
  ausgewertet, nicht beim Anlegen; neue Mitgliedschaften gelten also sofort.
- **Aktionen:** Teilmenge des Aktionskatalogs aus Konzept v3 §9 (ansehen, anlegen, bearbeiten,
  Transition, planen, Baseline setzen, Version abschließen), ohne die gesperrten Aktionen (6.4).
  Voreinstellung beim Anlegen: nur ansehen.
- **Ablauf:** Pflicht, höchstens 90 Tage. Verlängern heißt neuen Token anlegen.
- **Widerruf:** jederzeit durch den Entwickler, durch den Projektverwalter für sein Projekt (6.3) und
  durch den Administrator. Ein widerrufener Token wirkt beim nächsten Aufruf nicht mehr.
- **Speicherung:** nur als Hash; der Klartext wird einmal beim Anlegen angezeigt.
- Verliert der Entwickler ein Recht oder wird sein Konto gesperrt, verliert der Token es mit (folgt aus
  der Schnittmenge).

### 6.3 Agentengrenze des Projekts (vom Projektverwalter gesetzt)

Neue Einstellung je Projekt (Entscheidung des Auftraggebers, Variante 2 im Gespräch):

| Stufe | Wirkung |
|---|---|
| aus | Agent-Tokens wirken in diesem Projekt nicht |
| nur lesen | nur die Aktion ansehen |
| lesen und schreiben | Aktionen wie im Token, optional weiter eingeschränkt durch eine Aktionsliste des Projekts |

- **Ort (Festlegung durch Claude):** Das wiederverwendbare Rechteschema (§9) trägt nur einen
  Vorgabewert, damit er mit Projektvorlagen und Projektprofilen mitwandert. Die wirksame Grenze ist ein
  Projektzustand: Der Projektverwalter überschreibt den Vorgabewert für sein Projekt. So ändert er nie
  über ein geteiltes Schema fremde Projekte. Den Vorgabewert im Schema ändern nur Administratoren.
- **Voreinstellung (Festlegung durch Claude):** „aus“ für neue und bestehende Schemata, Projekte und
  alle Projektprofile. Agenten sind nur dort zugelassen, wo jemand es bewusst einschaltet.
- Der Projektverwalter sieht in der Projektverwaltung, welche Agent-Tokens im Projekt zuletzt gewirkt
  haben, und kann einzelne für sein Projekt sperren. Die Sperre ist ebenfalls ein Projektzustand.

### 6.4 Harte Sperre

Agent-Tokens erhalten nie die Aktionen **zustimmen und ablehnen** (Freigaben, Konzept v3 §5.3),
**Release veröffentlichen, Workflow deployen, Migration starten, Plugin freigeben** und **verwalten**,
auch wenn Entwickler und Projekt sie hätten. Ablehnen ist eingeschlossen (Festlegung durch Claude), weil
ein ablehnender Agent Transitionen blockieren und so in den Freigabeprozess eingreifen könnte. Ebenso
verwaltet ein Agent-Token keine Tokens. Freigaben und Deploys bleiben bei Menschen. Die Sperre ist im
Code fest, nicht konfigurierbar.

### 6.5 Sichtbarkeit

Es gilt dieselbe SQL-Rechteprüfung mit `security_level_id` wie für den Entwickler. Ein Agent sieht nie
mehr als sein Entwickler. Das dokumentierte Terminleck (anonyme Knoten mit Termin, §9) gilt für Agenten
genauso.

### 6.6 Erweiterbarkeit für autonome Agenten (später)

Der Principal eines Aufrufs wird so modelliert, dass ein späterer Agent mit eigener Identität ohne
Umbau hinzukommen kann: Ein Aufruf trägt **Handelnden** (Mensch, Agent im Auftrag, später autonomer
Agent, System) und **Auftraggeber** (bei Agent im Auftrag der Entwickler). Für autonome Agenten wird
dann nur ein eigenes Rechteobjekt statt der Rechte des Entwicklers in die Schnittmenge eingesetzt.

## 7. Nachvollziehbarkeit

- Jede Änderung im Verlauf (S1-2a, Historie) trägt Handelnden, Auftraggeber und Token-ID.
- Anzeige im Verlauf und an Kommentaren: „Agent X im Auftrag von Y“, optisch von menschlichen
  Beiträgen unterschieden.
- Filter in Abfragemodell und Filter-Baukasten (S1-5): „geändert durch Agenten“, „durch Agent X“,
  „im Auftrag von Y“.
- Benachrichtigungen (S1-8) nennen den Agenten und den Auftraggeber. Ob Agenten-Änderungen
  Benachrichtigungen auslösen, regelt der Benutzer wie bei anderen Ereignissen.
- Anlegen, Widerruf und Sperre von Agent-Tokens landen im Audit-Log (S1-12).

## 8. API und MCP-Server

### 8.1 REST

- Agent-Tokens werden als `Authorization: Bearer` gesendet, wie persönliche Tokens.
- Schreibende Aufrufe verlangen `If-Match` und einen Idempotenzschlüssel (§3.3). Für Agenten ist das
  wichtig, weil sie nach Abbrüchen gern wiederholen.
- Fehlermeldungen bei fehlendem Recht nennen, welche der drei Mengen (Entwickler, Token, Projekt) das
  Recht nicht enthält, ohne verborgene Objekte preiszugeben. So kann ein Agent dem Menschen sagen, was
  fehlt.
- Ratenbegrenzung (S1-12) je Token, getrennt von der des Entwicklers.
- `GET /api/v1/me` liefert dem Agenten seine wirksamen Rechte je Projekt.

### 8.2 MCP-Server

- Mitgeliefertes Programm, das auf dem Entwickler-PC läuft (stdio). Konfiguration: Server-URL und
  Agent-Token.
- Jedes Werkzeug entspricht einem oder wenigen REST-Aufrufen: Ticket lesen, suchen (Abfragemodell),
  kommentieren, Feld setzen, verlinken, Ticket anlegen, Transition ausführen, Anhang hochladen.
- Keine eigene Logik, keine Rechteprüfung, kein Zwischenspeicher mit Daten. Lehnt die API ab, gibt der
  MCP-Server die Begründung durch.
- Die Werkzeugliste wird aus der OpenAPI-Beschreibung abgeleitet oder gegen sie getestet, damit beide
  nicht auseinanderlaufen.

## 9. Einordnung in die Roadmap

| Paket | Änderung |
|---|---|
| S1-1b | Rechteschema um die Agentengrenze je Projekt erweitern (6.3), mit Verwaltungsoberfläche |
| S1-2a | Historie speichert Handelnden, Auftraggeber und Token-ID (7) |
| S1-7 | Agent-Tokens mit Zuschnitt, Ablauf und Widerruf (6.2) statt persönlicher Tokens, harte Sperre (6.4), Fehlermeldung mit Ursache (8.1), `GET /api/v1/me` |
| S1-5 | Filter „durch Agenten“ (7) |
| S1-12 | Ratenbegrenzung je Token, Audit-Einträge für Agent-Tokens |
| **S1-13 (neu)** | MCP-Server für lokale Agenten (8.2); Vorbedingung S1-7, S1-10; Größe K; folgt im laufenden Betrieb wie S1-8 und S1-10 bis S1-12 (Festlegung durch Claude) |

Neues Abnahmekriterium für Stufe 1: Angriffstests weisen nach, dass ein Token nie mehr kann als die
Schnittmenge aus 6.1 und nie eine gesperrte Aktion aus 6.4 ausführt, und dass es keinen anderen
Token-Typ ohne Zuschnitt gibt.

Folgearbeiten an den Dokumenten nach Freigabe dieses Entwurfs (Umfang des anschließenden Plans; Code
entsteht erst in Stufe 1): Konzept v3 §9 und §10.1 ergänzen (in §10.1
„persönliche Tokens“ durch zugeschnittene Tokens im Auftrag ersetzen), Roadmap Stufe 1 wie oben ändern,
Entscheidung im Entscheidungsregister eintragen. Die Mehraufwände in S1-1b, S1-2a, S1-5, S1-7 und S1-12
sowie S1-13 werden dabei geschätzt und als zugeordneter Umfang für G5 ausgewiesen, damit sie in die
Kalibrierung eingerechnet werden können.

## 10. Dem Umsetzer überlassen

- Datenmodell der Tokens und der Agentengrenze im Einzelnen, Format des Token-Klartexts.
- Genaue Werkzeugnamen und -parameter des MCP-Servers.
- Programmiersprache und Auslieferung des MCP-Servers (eigenes Paket oder Teil eines CLI).
- Darstellung der Agenten-Beiträge in der Oberfläche im Rahmen der Gestaltungsregeln.

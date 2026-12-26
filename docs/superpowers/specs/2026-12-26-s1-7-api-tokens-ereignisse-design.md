# S1-7: REST-Regeln, Tokens im Auftrag und Ereignisse – Entwurf

Stand: 2026-12-26. Paket S1-7 der Roadmap (Stufe 1, Größe G, übergreifend, Konzept v3 §3.3, §9, §10.1, §12; Agenten-Entwurf
`2026-12-15-agenten-api-design.md`, im Folgenden „AE“). Festlegungen stammen von Claude im Auftrag „Pakete durchziehen“ (MR,
Auftraggeber, 2026-12-25) und stehen dem Auftraggeber zur Nachprüfung offen (E-S1-1).

## 1. Zweck und Aufteilung

Programme und KI-Agenten arbeiten im Auftrag eines Menschen mit ProTrack, nie mit mehr Rechten als dieser. Die Oberfläche erfährt
von Änderungen, ohne ständig nachzufragen. Das Paket entsteht in zwei Teilen mit je eigenem Merge:

- **Teil 1:** Tokens im Auftrag, `GET /api/v1/me`, Idempotenz, Grenzen für Anfragen, OpenAPI.
- **Teil 2:** Content Security Policy und Ende-zu-Ende-Gerüst gegen einen echten Server, danach Outbox mit Worker und SSE-Invalidierung.

## 2. Nicht-Ziele

- Audit-Log und Ratenbegrenzung: S1-12. MCP-Server: S1-13. OAuth2, Webhooks, Plugins: Stufen 3 und 4.
- Autonome Agenten mit eigener Identität. Links zwischen Tickets und Anhänge gibt es noch nicht.
- Auslieferung der Oberfläche durch den Server oder einen Webserver: S1-9.

## 3. Anti-Ziele

- Ein Token kann etwas, das sein Mensch, sein Zuschnitt oder die Agentengrenze des Projekts nicht erlaubt.
- Ein neuer Endpunkt ist für Tokens offen, weil niemand daran gedacht hat.
- Ein Klartext-Token steht in Datenbank, Protokoll, Fehlermeldung oder Adresse.
- Eine Wiederholung nach einem Abbruch legt ein Ticket doppelt an.
- Ein Ereignis nennt jemandem ein Ticket oder Projekt, das er nicht sehen darf.

## 4. Teil 1: Tokens im Auftrag

### 4.1 Token

- Name (1 bis 80 Zeichen), Projekte (Liste von 1 bis 100, die der Mensch beim Anlegen alle sieht, oder „alle, in denen ich
  Mitglied bin“, als eigene Angabe gespeichert und beim Aufruf ausgewertet), Aktionen (Teilmenge
  der nicht gesperrten Aktionen, Vorgabe nur „ansehen“; „ansehen“ ist immer dabei), Ablauf in 1 bis 90 Tagen, Vorgabe 30.
- Zuschnitt und Ablauf ändern sich nie; dafür entsteht ein neuer Token. Höchstens 50 gültige Tokens je Konto.
- Klartext: `ptk_` und 32 Zufallsbytes in Base64url, nur in der Antwort auf das Anlegen. Gespeichert wird SHA-256; bei 256 Bit Zufall genügt
  ein schneller Hash. Die Antwort trägt `Cache-Control: no-store`.
- Widerruf durch den Menschen selbst oder einen Administrator, sofort wirksam und endgültig. Die Zeile bleibt, denn Historie und Kommentare
  verweisen darauf.
- Das Sperren eines Kontos und das Einlösen eines Passwortlinks widerrufen alle Tokens des Kontos endgültig, in derselben Transaktion. Wer sein
  Passwort selbst ändert, sieht die Zahl gültiger Tokens und kann alle mit widerrufen. Anlegen sperrt vorher das Konto, damit kein Token
  gleichzeitig entsteht und überlebt.
- Verlust einer Mitgliedschaft wirkt sofort, ihre Rückkehr ebenso.
- Die eigene Liste und die des Administrators nennen je Token, ob er gültig ist (Uhr der Datenbank), und seine letzte Nutzung in einem Projekt,
  ohne das Projekt zu nennen.

### 4.2 Wirksame Rechte

`wirksam = Rechte des Menschen ∩ Zuschnitt ∩ Agentengrenze ∩ nicht gesperrte Aktionen` (AE 6.1, 6.4). Der Projektverwalter sieht, welche
Tokens in seinem Projekt zuletzt gewirkt haben (Name, Mensch, Zeitpunkt, Anlagedatum und ob der Token noch gültig ist, aber weder Ablauf noch
Grund), und sperrt einzelne für sein Projekt oder gibt sie wieder frei.

- Jede Rechteabfrage über den Aufrufer nimmt den Handelnden (`Actor`), nicht mehr die Konto-ID. Für Menschen bleiben Ergebnis und SQL unverändert, auch der
  Wortlaut von `AccessPredicate` und die gemessenen Wege.
- Für Agenten kommt in derselben SQL-Anweisung eine zweite Bedingung hinzu. Sie liest eine View (Token, Projekt, Aktion), in der Zuschnitt, Grenze,
  Projektsperre, Widerruf und Ablauf schon verrechnet sind. Sie wirken damit an jeder Rechteprüfung, auch an der nach der letzten Sperre. Ein
  Aufruf, der sie bestanden hat, endet noch; ein Lesevorgang behält den Stand seines Beginns.
- Ob ein drittes Konto ein Ticket sehen darf (Verantwortlicher, Benutzerfeld), wird immer mit dessen menschlichen Rechten geprüft, über eine eigene
  Methode `levelsVisibleTo(userId, projectId)`.
- „Ansehen“ gilt bei den Grenzen „nur lesen“ und „lesen und schreiben“ immer, auch wenn eine Aktionsliste es nicht nennt.
- Bedingungen an Übergängen werten `hasRole` mit den Rollen des Menschen aus. Melder eines Tickets bleibt der Mensch, die Historie nennt den Agenten.
- Das Admin-Kennzeichen des Menschen gilt für Tokens nicht.

### 4.3 Endpunkte

- Anfragen mit der Kopfzeile `Authorization` laufen durch eine eigene, zustandslose Filterkette ohne Sitzung, CSRF, Abmeldung und offene Pfade. Alles
  außer einem gültigen `Bearer` ist 401 `token.invalid`; nie zählt ersatzweise die Sitzung. Ein Token in Adresse oder Körper wird nicht gelesen.
- Der Prinzipal eines Tokens ist ein eigener Typ in `project`, sein Name ist keine Konto-ID; `CurrentAccount.require()` weist ihn ab. Nur
  `project.CurrentActor` macht aus der Anmeldung einen `Actor`; ein Architekturtest sichert das.
- **Offen nur auf Ansage:** Jeder Endpunkt ist für Tokens geschlossen, bis er mit seiner Aktion gekennzeichnet ist. Ein
  `HandlerInterceptor` prüft das vor dem Lesen des Körpers; Dienste zur Verwaltung mit Handelndem weisen Agenten zusätzlich selbst ab. Ein Test zählt alle Endpunkte
  auf und vergleicht mit einer eingecheckten Liste.
- Offen sind: `me`, sichtbare Projekte lesen, Tickets lesen, suchen, anlegen, bearbeiten, umhängen, Kommentare, Historie, Ablauf lesen, Übergang und
  Wiedereröffnen, Typen mit ihren Feldern, die Liste der Felder (`GET …/fields`, nennt die Grenzen der Werte), Stufen (`security-levels`), `workflow-statuses`, `query-fields`, `query-people` und die
  OpenAPI-Beschreibung. Alles andere ist geschlossen, auch `PUT …/security-level`.
- Umhängen braucht „verwalten“, sobald sich Stufen ändern; das ist Tokens damit verwehrt.
- Ein Agent bearbeitet und löscht nur Kommentare desselben Tokens, auch wenn sein Mensch mehr dürfte. Bearbeitet der
  Mensch den Kommentar seines Agenten, bleibt der Agent als Verfasser stehen.

### 4.4 Antworten

- Unbekannter, abgelaufener oder widerrufener Token: immer dieselbe Antwort 401 `token.invalid`.
- Fehlt ein Recht: 403 `token.forbidden` mit `cause` `user`, `token` oder `project` und der fehlenden Aktion. Reihenfolge: (1) Token gültig, sonst 401;
  (2) Endpunkt offen, sonst `token`; (3) Mensch sieht das Projekt, sonst 404; (4) Projekt im Zuschnitt, sonst `token`; (5) Grenze an und Token nicht
  gesperrt, sonst `project`; (6) Mensch sieht das Ticket, sonst 404; (7) Aktion erlaubt, sonst zuerst `user`, dann `token`, dann `project`. Die
  Ursache wird erst nach der Ablehnung bestimmt. Beim Anlegen unter einem Elternteil kommt das Recht „anlegen“ vor der Sicht auf das Elternteil.
  Fehlerhafte Anfragen (400, 428) kommen vor dem Recht zur Aktion, für verborgene und fehlende Tickets gleich.
- `GET /api/v1/me`: Konto, Art des Handelnden, bei Tokens Name, Ablauf und Zuschnitt, dazu je Projekt die wirksamen Aktionen. Listen, Suche und `me`
  nennen einem Token nur Projekte seines Zuschnitts, die der Mensch sieht; `me` zeigt dort auch Grenze „aus“ und Sperre mit leerer Liste.
- Historie und Kommentare nennen bei Agenten Namen des Tokens und Menschen. Die Suche filtert nach Token; die Auswahl nennt nur
  Tokens aus Einträgen der Historie, die der Aufrufer sehen darf, höchstens 50.
- Alle Tokens eines Kontos teilen sich 2 Plätze der Suche, getrennt von den 3 der Oberfläche.

### 4.5 Idempotenz

- `Idempotency-Key` (1 bis 200 druckbare ASCII-Zeichen) bei `POST`, die etwas anlegen oder auslösen: Ticket, Kommentar, Übergang, Wiedereröffnen. Für
  Tokens Pflicht (400 `request.idempotencyKeyRequired`), für Sitzungen freiwillig. Suchen braucht keinen.
- Der Schlüssel gilt je Token, sonst je Konto, 24 Stunden. Gespeichert werden Fingerabdruck der Anfrage (SHA-256 über Methode, Projekt, Pfad, `If-Match`
  und gelesenes JSON), HTTP-Status und Verweis auf das Ergebnis, nie Inhalte, und nur bei Erfolg.
- Gleiche Anfrage: Das Ergebnis wird mit den heutigen Rechten gelesen und kommt mit ursprünglichem Status, heutigem Stand und
  `Idempotency-Replayed: true`; ist es nicht mehr sichtbar, 404. Andere Anfrage mit gleichem Schlüssel: 422 `request.idempotencyKeyReused`.
- Läuft unter dem Schlüssel schon ein Aufruf, folgt sofort 409 `request.idempotencyKeyInProgress` mit `Retry-After: 1`. Warten hielte je Anfrage eine
  Verbindung des Pools.
- Der Schlüssel kommt nach Token, Endpunkt und Sicht auf das Projekt, aber vor dem Recht zur Aktion, `If-Match` und Inhalt; sonst ergäbe ein wiederholter
  Übergang 412. Schlüssel und Wirkung stehen in einer Transaktion um die vier Aufrufe; die Antwort geht nach dem Commit hinaus.
- Jedes Einfügen löscht bis zu 100 abgelaufene Zeilen.
- `If-Match` bleibt, wie es ist. `PATCH`, `PUT` und `DELETE` wirken dadurch höchstens einmal; nach einem Abbruch liest der Aufrufer neu. Das weicht von AE 8.1
  ab (dort `If-Match` und Schlüssel bei jedem schreibenden Aufruf).

### 4.6 Grenzen und offene Punkte früherer Pakete

- Ein Anfragekörper hat höchstens 2 MiB, sonst 413 `request.tooLarge`, geprüft an der Kopfzeile und beim Lesen. Uploads (S1-10)
  bekommen eine eigene Grenze.
- Kindtickets und Kommentare bekommen Seiten (Vorgabe 50, höchstens 100). Kindtickets und oberste Tickets kommen ohne Beschreibung, mit eigenem
  Antworttyp; die Historie kürzt Werte über 1 000 Zeichen und sagt es mit `truncated`.
- Unpassendes `Accept` wird überall vor dem Schreiben abgelehnt.
- Der Wechsel eines Datentyps bleibt in einer Transaktion und endet nach 5 Minuten mit 422
  `fieldMigration.tooSlow`; die Restzeit gilt je Anweisung.
- Verliert jemand durch geänderte Rechte die Sicht, bleibt er als Verantwortlicher eingetragen (Konzept 9).

### 4.7 OpenAPI

`GET /api/v1/openapi.json` für Angemeldete und Tokens liefert die eingecheckte Datei `docs/api/openapi.json`. springdoc 3.3.x (Apache-2.0, ohne
Swagger-Oberfläche) erzeugt sie nur im Test, der beides vergleicht; eine Probe mit Kotlin 2.4 geht voraus. Zu jedem Körper, der als JSON-Baum gelesen
wird, gibt es ein Schema, aus dem auch der Leser seine erlaubten Felder nimmt. Ein Test lehnt Endpunkte ohne Schema, Aktion, Zugang für Tokens und
Fehlerschlüssel ab.

### 4.8 Oberfläche

- Konto: Tokens anlegen (Klartext einmal mit Kopieren), ansehen, widerrufen. Administratoren: Tokens eines Kontos ansehen und widerrufen.
- Projekteinstellungen: Tokens, die im Projekt gewirkt haben, sperren und freigeben, neben der vorhandenen Agentengrenze.

### 4.9 Umsetzung

Tokens gehören dem Modul `project`, denn ihr Zuschnitt nennt Projekte und Aktionen und `identity` kennt beide nicht. Dass `web`
Tokens prüft, ergibt keinen Zyklus. Tabellen: `access_token`,
`access_token_project`, `access_token_action`, `project_token_block`, `project_token_use` (höchstens eine Schreibung je Minute, nach
der Anfrage in eigener Transaktion). Als Wirken in einem Projekt zählt jeder Aufruf, der dort „ansehen“ durfte, gleich mit welchem Status er endet;
sonst könnte ein Token der Aufzeichnung und damit der Projektsperre ausweichen. Eine Suche über alle Projekte zählt, wie
`query-fields` und `query-people` ohne Projekt, in jedem Projekt, das der Token dabei lesen durfte, auch ohne Treffer: Schon die Trefferzahl verrät Inhalte.
Nicht gezählt werden `me`, `GET /projects` und `openapi.json`: Sie nennen nur Stammdaten der Projekte, keine Tickets. `activity.token_id`
und Kommentare bekommen einen Fremdschlüssel mit `ON DELETE RESTRICT`.

Neues Modul `platform`: kennt nur `common`, darf von allen Fachmodulen benutzt werden und besitzt `idempotency_key`, in Teil 2 die Outbox. Token und Konto
stehen dort als ID ohne Fremdschlüssel. Konzept 3.2, arc42 und die Architekturtests ziehen nach.

## 5. Teil 2: Ereignisse, CSP, Ende-zu-Ende

- **Outbox:** Fachliche Änderungen schreiben ihr Ereignis in derselben Transaktion (Art, Projekt, Ticket, Handelnder, Zeit; keine Inhalte). Ein
  Worker je Server holt mit `SKIP LOCKED`, liefert mindestens einmal, wiederholt mit wachsendem Abstand und legt nach 10 Versuchen als fehlgeschlagen
  ab, je Empfänger mit eigenem Zustellstand. Ereignisse verweisen auf den Eintrag der Historie. Erledigtes verschwindet nach 7 Tagen.
- **SSE:** `GET /api/v1/events` sendet nur „Projekt X hat sich geändert“ und „Ticket Y hat sich geändert“. Vor jedem Senden entscheidet die heutige
  Rechteprüfung. Höchstens 5 Verbindungen je Konto; nur für Sitzungen; sie enden mit Sitzung oder Sperre, und ein offener Tab
  verlängert die Sitzung nicht. Eine wartende Verbindung hält keine Datenbankverbindung. Nach einer Lücke lädt die Oberfläche neu.
- **Mehrere Server:** Benachrichtigung über `LISTEN/NOTIFY`, kein Broker; der Worker sendet sie, nicht die fachliche Transaktion.
- **CSP:** Antworten der API verbieten alles (`default-src 'none'; frame-ancestors 'none'`). Die Richtlinie der Oberfläche steht an einer Stelle im
  Repository, ohne `unsafe-inline` für Skripte (für Style-Attribute nötig, solange `dhtmlx-gantt` sie setzt), und gilt schon in der Vorschau; S1-9 liefert sie aus.
- **Ende-zu-Ende:** Playwright gegen echten Server und Datenbank in `./ci.sh`; die vorhandenen Tests mit nachgestellten Antworten bleiben.

## 6. Prüfung

- Angriffstests (Abnahme der Stufe 1): Für jede Kombination aus Recht des Menschen, Zuschnitt, Grenze und Sperre kann der Token genau die
  Schnittmenge, auf jedem offenen Endpunkt und in der Suche; keine gesperrte Aktion ist je erreichbar; es gibt keinen Token ohne Zuschnitt.
- Widerruf, Ablauf, Kontosperre und Projektsperre wirken beim nächsten Aufruf und in einem laufenden an der nächsten Rechteprüfung.
- Klartext in keiner Tabelle, keinem Protokoll und keiner Fehlermeldung.
- Idempotenz unter Gleichzeitigkeit, nach Abbruch, nach Rechteverlust und mit anderem Körper.
- Menschliche Wege: gleiche Ergebnisse, Planform-Tests unverändert grün; dazu Planform für Agenten bei Suche und Ticketliste.
- Rauchtest über REST und Browser gegen einen echten Server, samt Aktualisierung vom Stand `main`.

## 7. Offene Punkte aus Teil 1

- Zu Beginn von Teil 2: Scheitert das Laden der eigenen Tokenliste und wird danach ein Token angelegt, gilt die Liste als geladen. Geht dann beim nächsten
  Anlegen die Antwort verloren, kann der Dialog einen älteren Token gleichen Namens als neu nennen (`TokenManager.tsx`, `closeCreate`). Eine nicht geladene
  Liste muss nicht geladen bleiben, mit Test für diese Folge.
- S1-12: Die Projektliste der Tokens zeigt höchstens 100 Einträge. 100 gültige gesperrte Tokens können einen gültigen ungesperrten verdrängen; mit Seiten zu lösen.

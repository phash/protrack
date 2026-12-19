# S1-1b: Projekte, Rollen, Rechteschemata, Sichtbarkeit, Agentengrenze – Entwurf

Stand: 2026-12-19. Paket S1-1b der Roadmap (Stufe 1, Größe M, Modul `project` und Oberfläche, Konzept v3 §9).

## 1. Zweck

Stufe 1 hat das Ziel, dass das Team die Entwicklung von ProTrack in ProTrack führt. Nach S1-1a gibt es
Konten und Gruppen; es fehlen Projekte und die Frage, wer in einem Projekt was darf und was sieht. S1-1b
liefert das Rechtemodell aus Konzept §9 (Benutzer → Gruppen → Projektrollen → Berechtigungen, Schemata
wiederverwendbar), die Sichtbarkeitsstufen und die Agentengrenze aus dem Agenten-Entwurf
(`docs/superpowers/specs/2026-12-15-agenten-api-design.md` §6.3), jeweils mit Verwaltungsoberfläche.

S1-1b ist eines der drei Pakete, an denen die Wirkung der KI auf Routinearbeit gemessen wird (Roadmap §2).
Nach G5 baut die KI, und der Auftraggeber prüft allein mit rund 5 Stunden je Woche; der Entwurf hält den
Umfang deshalb knapp.

## 2. Ausgangslage

- Schema `project` aus Stufe 0 (V0003, V0004, V0011): `project (id, key, name, time_zone)`,
  `security_level (id, project_id, key, rank)`, `project_role (id, project_id, key, clearance_rank)`,
  `role_permission (role_id, action)` mit CHECK auf die 13 Aktionen, `role_member (role_id, group_id)`.
  Rollen hängen direkt am Projekt; wiederverwendbare Schemata gibt es nicht.
- Leseviews: `v_project_project_v1 (id, key, name, time_zone)`, `v_project_security_level_v1 (id,
  project_id, key, rank)`, `v_project_role_grant_v1 (project_id, group_id, action, clearance_rank)`.
  Veröffentlichte Views ändern ihre Spalten nie; neue Spalten kommen in `_v2`.
- Die Rechteprüfung in SQL (`query.internal.AccessPredicateSql`, Wortlaut A nach E-G3-4) liest nur
  `v_identity_group_member_v1`, `v_project_role_grant_v1` und `v_project_security_level_v1`.
  Gleichwertigkeit und Angriffe prüfen `AccessPredicateEquivalenceIT` und `AccessPredicateAttackIT`,
  die Planform `OpenTicketsPlanShapeIT` und die Tests unter `perf/src/test/.../plan`.
- `work_item.security_level_id` verweist auf `security_level (id)`; der Trigger
  `work_item_security_inheritance` (V0006) liest Ränge über `v_project_security_level_v1` und prüft, dass
  die Stufe zum Projekt der Zeile gehört und ein Kind nie restriktiver ist als sein Elternteil.
- `PermissionAction` (Modul `project`) kennt die 13 Aktionen aus Konzept §9.
- Der Datengenerator in `perf` (`CopyDataGenerator`) befüllt die Tabellen aus Stufe 0.
- Aus S1-1a: Modul `web` (Spring Security, Sitzung, `problem+json` mit `key`), Admin-Kennzeichen
  `app_user.is_admin`, Controller im Fachmodul unter `<modul>.http`, Oberfläche mit Routing und
  Verwaltungsseiten für Konten und Gruppen.
- Es gibt noch keine Instanz mit echten Daten; die eigene Instanz kommt mit S1-9.

## 3. Ziele

1. **Rollen** als globale Objekte (Schlüssel, Name), zum Beispiel „Projektleiter“, „Entwickler“, „Gast“.
2. **Rechteschema** (wiederverwendbar): je Rolle die erlaubten Aktionen aus den 13 Aktionen; dazu der
   Vorgabewert der Agentengrenze.
3. **Sichtbarkeitsschema** (wiederverwendbar, eigenes Schema neben dem Rechteschema): geordnete Stufen mit
   Schlüssel, Name und Rang; je Rolle die strengste Stufe, die sie sieht; eine Vorgabestufe für neue
   Arbeitspakete.
4. **Projekte** anlegen und bearbeiten (Schlüssel, Name, Zeitzone), mit genau einem Rechteschema und genau
   einem Sichtbarkeitsschema.
5. **Mitglieder** je Projekt: welche Gruppe hat welche Rolle.
6. **Agentengrenze** je Projekt: aus, nur lesen, lesen und schreiben (optional mit Aktionsliste);
   Vorgabewert aus dem Rechteschema, wirksamer Wert als Projektzustand.
7. **Verwaltungsoberfläche** für Rollen, beide Schemata und Projekte (Administrator) sowie
   Projekteinstellungen (Projektverwalter).
8. Die Rechteprüfung in SQL liefert danach dieselben Ergebnisse aus dem neuen Modell, ohne dass sich ihr
   Wortlaut ändert.

## 4. Nicht-Ziele

- Sichtbarkeitsstufe am einzelnen Container setzen und ändern: mit S1-2a (es gibt vorher keine Container in
  der Oberfläche). S1-1b liefert dafür die Stufen und die Vorgabestufe.
- Abweichende Stufen je Einzelticket in der Oberfläche: nach 1.0 (Konzept §9).
- Tokens im Auftrag, Sperre einzelner Agent-Tokens je Projekt, Anzeige zuletzt wirkender Tokens,
  `GET /api/v1/me` mit wirksamen Rechten, OpenAPI: S1-7.
- Wechsel des Sichtbarkeitsschemas eines Projekts, das schon Arbeitspakete hat (braucht eine Zuordnung der
  Stufen): später, eigener Entwurf.
- Projektprofile (Konzept §9): später.
- Projekt löschen oder archivieren.
- Audit-Log der Verwaltungsaktionen: S1-12.
- Optimierung der Rechteprüfung: bleibt bei G3 (zurückgestellt, E-G3-16).
- Ein Rollen- oder Rechtemodell auf Systemebene. Das Admin-Kennzeichen bleibt das einzige Systemrecht.
- Englische Texte: Stufe 4.

## 5. Anti-Ziele

Was S1-1b scheitern ließe, auch wenn es technisch läuft:

- Ein Benutzer sieht über die Rechteprüfung in SQL ein Arbeitspaket, das er nach dem Modell nicht sehen
  darf, oder ein Projekt, in dem er „ansehen“ nicht hat.
- Ein Projektverwalter ändert über ein geteiltes Schema die Rechte fremder Projekte.
- Der Wortlaut der Rechteprüfung in SQL ändert sich, oder ihre Planform verschlechtert sich ohne Befund.
- Eine Änderung an einem Schema verletzt die Vererbung der Sichtbarkeit bestehender Arbeitspakete.
- Die Agentengrenze steht irgendwo ohne bewusstes Einschalten auf etwas anderem als „aus“, oder eine
  Aktion der harten Sperre lässt sich in die Aktionsliste aufnehmen.
- Ein Umfang, der S1-2a oder S1-7 vorwegnimmt.

## 6. Bauweisen

Wo die Sichtbarkeit einer Rolle steht:

| Variante | Bewertung |
|---|---|
| A: Freigabe als Rang an der Rolle im Rechteschema | Einfach, aber Rechte und Sichtbarkeit wären in einem Schema verschränkt. Nicht gewählt. |
| B: Freigabe je Projekt an der Mitgliedschaft | Flexibel, aber jedes Projekt pflegt mehr; die View braucht einen Join mehr. Nicht gewählt. |
| **C: eigenes Sichtbarkeitsschema (gewählt)** | Rechte und Sichtbarkeit unabhängig kombinierbar, wie bei Jira. Kosten: ein Schema mehr in der Oberfläche. |

Ordnung der Stufen im Sichtbarkeitsschema:

| Variante | Bewertung |
|---|---|
| **A: geordnet (gewählt)** | Wer eine Stufe sieht, sieht alle offeneren. Je Rolle genügt die strengste sichtbare Stufe; die Rechteprüfung bleibt ein Rangvergleich, und die strikte Vererbung bleibt eindeutig. |
| B: frei zugeordnet | Fälle wie „Kunde sieht Kundensicht, aber nicht Intern“; die Rechteprüfung bräuchte eine Mitgliedschaftsliste statt eines Rangvergleichs (Risiko für die Leistung bei zurückgestelltem G3), und „nie restriktiver als der Container“ wäre ohne Ordnung nicht definiert. Verworfen. |

Entscheidungen im Chat am 2026-12-19 (MR, Auftraggeber): eigenes Sichtbarkeitsschema (C); geordnete Stufen
(A); Rollen global, Zuständigkeiten, Regeln und Oberfläche wie in Abschnitt 7 vorgeschlagen („ok“).
Nach der Prüfung des Entwurfs durch einen Bauenden ergänzt (Festlegungen durch Claude, markiert): Rang 0 für
jede Rolle, Kopie des Vorgabewerts der Agentengrenze beim Anlegen, Einfügen von Stufen per Position mit
Neunummerierung, optionale Startgruppe, Abbruch der Migration bei vorhandenen Daten.

## 7. Entwurf

### 7.1 Datenmodell (Modul `project`, neue Migrationen im Ordner `project`)

Neue Tabellen:

- `role (id, key, name)`: global; `key` eindeutig und nach dem Anlegen unveränderlich.
- `permission_scheme (id, key, name, agent_limit_default)`; `agent_limit_default` mit den Werten `off`,
  `read`, `read_write`, Vorgabe `off`.
- `permission_scheme_grant (scheme_id, role_id, action)` mit demselben CHECK auf die 13 Aktionen wie bisher
  `role_permission`.
- `security_scheme (id, key, name)`.
- `security_scheme_level (id, scheme_id, key, name, rank)`; `UNIQUE (scheme_id, key)`,
  `UNIQUE (scheme_id, rank)`; Rang 0 ist die offenste Stufe, höherer Rang ist restriktiver (wie bisher).
- `security_scheme_clearance (scheme_id, role_id, level_id)`: die strengste Stufe, die die Rolle sieht.
  Gespeichert wird die Stufe, nicht ihr Rang, damit Einfügen einer Stufe keine Freigabe verschiebt. Die
  offenste Stufe (Rang 0) sieht jede Rolle ohne eigene Zeile; eine Rolle ohne Zeile sieht also genau Rang 0.
  Damit verliert keine Rolle mit Rechten ihr Projekt, nur weil im Sichtbarkeitsschema eine Angabe fehlt.
  (Festlegung durch Claude nach Prüfung des Entwurfs.)
- `project_member (project_id, role_id, group_id)`, Primärschlüssel über alle drei Spalten.
- `project_agent_limit (project_id, mode, actions)`: wirksame Grenze, genau eine Zeile je Projekt. Beim
  Anlegen des Projekts wird der Vorgabewert des Rechteschemas hineinkopiert; danach ändert ihn nur der
  Projektverwalter oder Administrator. Ändert ein Administrator später den Vorgabewert eines Schemas oder
  wechselt ein Projekt sein Rechteschema, bleibt die wirksame Grenze bestehender Projekte unverändert; so
  schaltet niemand Agenten in fremden Projekten stillschweigend ein. (Festlegung durch Claude nach Prüfung
  des Entwurfs.) `actions` ist NULL (alle Aktionen wie im Token) oder eine Liste aus den Aktionen
  außerhalb der harten Sperre; nur bei `read_write` erlaubt.

Geänderte Tabellen:

- `project` erhält `permission_scheme_id` und `security_scheme_id` (NOT NULL, `ON DELETE RESTRICT`),
  `default_level_id` (Vorgabestufe für neue Arbeitspakete, aus dem Sichtbarkeitsschema des Projekts) und
  `created_at`, `updated_at`. `key` bleibt nach dem Anlegen unveränderlich.
- `security_level` bleibt als **Stufe eines Projekts** bestehen, weil `work_item.security_level_id`, der
  Trigger und die Rechteprüfung auf sie zeigen: `security_level (id, project_id, scheme_level_id)`.
  Schlüssel und Rang liest man über `security_scheme_level`. Je Projekt und Stufe seines Schemas gibt es
  genau eine Zeile; sie entsteht beim Anlegen des Projekts und beim Hinzufügen einer Stufe zum Schema für
  alle Projekte, die es nutzen.
- `project_role`, `role_permission` und `role_member` entfallen.

Views (Verträge bleiben):

- `v_project_security_level_v1 (id, project_id, key, rank)`: neu definiert als Join von `security_level` mit
  `security_scheme_level`; Spalten und Bedeutung unverändert. Der Trigger `work_item_security_inheritance`
  bleibt dadurch unverändert.
- `v_project_role_grant_v1 (project_id, group_id, action, clearance_rank)`: neu definiert aus
  `project_member`, `permission_scheme_grant` (über das Rechteschema des Projekts) und
  `security_scheme_clearance` (über das Sichtbarkeitsschema des Projekts, Rang der Freigabestufe; ohne
  Zeile Rang 0).
- `v_project_project_v1` bleibt unverändert; neue Spalten bei Bedarf in `v_project_project_v2`.
- Die View-Verträge (`ViewContractTest`) und die Tabellenbesitz-Regeln gelten weiter. Werden Views neu
  definiert, statt neue Versionen anzulegen, steht der Grund in der Migration: Spalten und Bedeutung bleiben
  gleich, nur die Quelle ändert sich. (Festlegung durch Claude.)

Bestehende Daten: Es gibt keine Instanz mit echten Daten. Die Migration übernimmt keine Daten; sie bricht
mit einer klaren Meldung ab, wenn `project`, `security_level`, `project_role`, `role_permission`,
`role_member` oder `work_item` Zeilen enthalten, statt sie stillschweigend zu verwerfen oder zu raten.
Datenbanken mit Messdaten aus Stufe 0 werden neu erzeugt. Die Entwicklungsdatenbank aus S1-1a enthält keine
Projekte und läuft durch. Testdaten (`TestData`) und der
Datengenerator in `perf` werden auf das neue Modell umgestellt. (Festlegung durch Claude.)

### 7.2 Startdaten (per Migration)

- Rollen: `lead` „Projektleiter“, `developer` „Entwickler“, `guest` „Gast“.
- Rechteschema `standard` „Standard“: Projektleiter alle 13 Aktionen; Entwickler ansehen, anlegen,
  bearbeiten, Transition, planen; Gast ansehen. Vorgabe Agentengrenze `off`.
- Sichtbarkeitsschema `standard` „Standard“ mit einer Stufe `project` „Projekt“ (Rang 0); Freigabe dieser
  Stufe für alle drei Rollen.

### 7.3 Regeln

- **Projektschlüssel:** Großbuchstaben und Ziffern, 2 bis 10 Zeichen, beginnt mit einem Buchstaben,
  eindeutig; nach dem Anlegen fest, weil Ticket-Schlüssel ihn tragen. Zeitzone: gültige IANA-Kennung.
- **Geordnete Freigabe:** Eine Rolle sieht ihre Freigabestufe und alle Stufen mit kleinerem Rang. Die
  Oberfläche zeigt das als Matrix und setzt die Häkchen darunter selbst.
- **Stufen eines Schemas:** Neue Stufen dürfen an jeder Stelle der Ordnung eingefügt werden; die API nimmt
  dafür eine Position (vor oder nach einer Stufe), keinen Rang. Der Server nummeriert die Ränge in derselben
  Transaktion lückenlos neu (Eindeutigkeit dafür `DEFERRABLE`); die Ränge bestehender Stufen können sich
  dabei ändern, ihre Reihenfolge nie. Weil Vererbung und Freigabe nur von der Reihenfolge abhängen, bleiben
  bestehende Arbeitspakete gültig. Umsortieren bestehender Stufen gibt es nicht. Eine Stufe lässt sich nur löschen, wenn kein Arbeitspaket, keine Freigabe und keine
  Vorgabestufe eines Projekts auf sie zeigt. Das Schema behält mindestens eine Stufe.
- **Schemawechsel:** Ein Projekt wechselt sein Rechteschema jederzeit. Sein Sichtbarkeitsschema wechselt es
  nur, solange es keine Arbeitspakete hat; dabei werden seine `security_level`-Zeilen ersetzt und die
  Vorgabestufe neu gewählt.
- **Löschen:** Rolle, Rechteschema und Sichtbarkeitsschema lassen sich nur löschen, wenn nichts mehr auf sie
  zeigt (Projekt, Mitgliedschaft, Freigabe, Recht). Die Ablehnung nennt den Grund.
- **Projekt anlegen:** Das Formular nimmt optional eine Gruppe, die die Rolle mit „verwalten“ im
  gewählten Rechteschema erhält (beim Standardschema `lead`). Ohne Gruppe ist zunächst nur der Administrator
  zuständig.
- **Agentengrenze:** Werte `off`, `read`, `read_write`. Aktionsliste nur bei `read_write`; wählbar sind nur
  ansehen, anlegen, bearbeiten, Transition, planen, Baseline setzen, Version abschließen. Die Aktionen der
  harten Sperre (zustimmen einschließlich ablehnen, Release veröffentlichen, Workflow deployen, Migration
  starten, Plugin freigeben, verwalten) lehnt der Server ab, auch über die API. In S1-1b wird die Grenze nur
  gespeichert und angezeigt; wirksam wird sie mit den Tokens in S1-7.
- **Gruppen löschen** (aus S1-1a) entfernt künftig auch ihre Projektmitgliedschaften; die Sichtbarkeit
  endet damit sofort (Test „Mitglied entfernt“).
- **Projektschlüssel** prüft der Dienst, nicht ein CHECK in der Datenbank, damit Test- und Messdaten mit
  eigenen Schlüsseln (`P000` usw.) weiter anlegbar bleiben.

### 7.4 Zuständigkeiten

- **Administrator** (Admin-Kennzeichen aus S1-1a, entspricht „verwalten“ auf Systemebene): Rollen,
  Rechteschemata und Sichtbarkeitsschemata anlegen, ändern und löschen; Projekte anlegen und bearbeiten;
  Schemata zuweisen; Vorgabewert der Agentengrenze ändern. Er kann auch alles, was der Projektverwalter kann.
- **Projektverwalter:** wer im Projekt die Aktion „verwalten“ hat. Er pflegt die Mitglieder, setzt die
  Vorgabestufe und die wirksame Agentengrenze seines Projekts. Name, Schlüssel und Schemata ändert er nicht.
- **Projektliste:** Ein Benutzer sieht die Projekte, in denen er „ansehen“ hat. Der Administrator sieht in
  der Verwaltung alle Projekte. Das Admin-Kennzeichen gibt keine Leserechte auf Arbeitspakete; dafür braucht
  auch der Administrator eine Rolle im Projekt (wie bisher über die Rechteprüfung in SQL).
- Die Prüfung „verwalten im Projekt“ liest dieselbe View `v_project_role_grant_v1` wie die Rechteprüfung in
  SQL. Das Admin-Kennzeichen wird wie in S1-1a bei jeder Anfrage frisch geladen.

### 7.5 Modulschnitt

- `project` (öffentliche API): Rollen, Rechteschemata, Sichtbarkeitsschemata, Projekte, Mitglieder,
  Agentengrenze, Abfrage „darf Benutzer X Aktion Y im Projekt Z“ und „sichtbare Projekte“. SQL nur in
  `project.internal`; Controller in `project.http`.
- `project` nutzt von `identity` nur die öffentliche API (Gruppe existiert, aktueller Benutzer). Dass
  Gruppen-Löschen Mitgliedschaften entfernt, läuft über ein Ereignis von `identity` oder einen
  Fremdschlüssel mit `ON DELETE CASCADE`; die Wahl trifft der Bauende im Rahmen der Modulregeln.
- `PermissionAction` erhält die Kennzeichnung der harten Sperre (`agentBlocked`) als einzige Quelle für
  Server und Oberfläche.

### 7.6 HTTP-Schnittstelle (`/api/v1`, JSON)

- Administrator: `/api/v1/admin/roles`, `/api/v1/admin/permission-schemes`,
  `/api/v1/admin/security-schemes` (mit Stufen und Freigaben), `/api/v1/admin/projects` (anlegen,
  bearbeiten, Schemata zuweisen).
- Projekt: `GET /api/v1/projects` (sichtbare Projekte), `GET /api/v1/projects/{key}`,
  `/api/v1/projects/{key}/members`, `/api/v1/projects/{key}/agent-limit`,
  `/api/v1/projects/{key}/default-level`; ändernd nur mit „verwalten“ im Projekt oder Admin-Kennzeichen.
- Fehler als `problem+json` mit `key` wie in S1-1a; ohne Recht 403. Ein Projekt, das der Benutzer nicht
  sehen darf, antwortet mit 404, nicht 403, damit seine Existenz nicht durchsickert.

### 7.7 Oberfläche

```
Verwaltung:  Konten | Gruppen | Rollen | Rechteschemata | Sichtbarkeitsschemata | Projekte
Rechteschema:         Matrix Rolle × 13 Aktionen (Häkchen) + Vorgabe Agentengrenze
Sichtbarkeitsschema:  Stufen von offen nach streng, je Stufe Rollen; Häkchen erzwingen die Ordnung
Projekte (Admin):     Liste, anlegen, bearbeiten, Schemata zuweisen
Projekt › Einstellungen (Projektverwalter): Mitglieder (Rolle → Gruppen), Vorgabestufe, Agentengrenze
Projekte (alle):      Liste der sichtbaren Projekte mit Link auf die Einstellungen, wo erlaubt
```

Aktionen der harten Sperre erscheinen in der Aktionsliste der Agentengrenze nicht oder deaktiviert mit
Hinweis. Texte im Katalog `de`.

### 7.8 Nachtrag in Konzept und Roadmap

Vor dem Code erhält Konzept §9 einen Nachtrag mit Verweis auf diesen Entwurf: Rollen global, Rechteschema
und Sichtbarkeitsschema als zwei wiederverwendbare Schemata, geordnete Stufen mit Freigabe je Rolle, Ordnung
bestehender Stufen fest. Die Zeile S1-1b der Roadmap nennt zusätzlich das Sichtbarkeitsschema und verschiebt
die Stufe am einzelnen Container nach S1-2a; Größe M bleibt. Die Zeile S1-2a erhält „Sichtbarkeitsstufe je
Container setzen“. Spanne und Summen ändern sich nicht. (Festlegung durch Claude.)

## 8. Prüfung

- Integrationstests gegen PostgreSQL (Testcontainers) für alle Regeln aus 7.3, Startdaten aus 7.2 und
  Zuständigkeiten aus 7.4.
- Rechteprüfung: `AccessPredicateEquivalenceIT`, `AccessPredicateAttackIT`, `WorkItemQueriesAccessIT`,
  `SecurityInheritanceIT` und die Planform-Tests bleiben grün, auf Daten aus dem neuen Modell. Neu: ein Test
  je Weg, auf dem Sichtbarkeit entsteht oder endet (Mitglied entfernt, Recht entzogen, Freigabe gesenkt,
  Schema gewechselt, Stufe eingefügt).
- Sicherheit per MockMvc: Nicht-Administrator 403 auf `/api/v1/admin/**`; Mitglied ohne „verwalten“ 403
  auf ändernde Projektpfade; fremdes Projekt 404; Aktion der harten Sperre in der Aktionsliste 400.
- Architekturtests grün (Tabellenbesitz, Modulgrenzen, View-Verträge); `perf`-Tests und der Datengenerator
  laufen auf dem neuen Modell.
- Oberfläche: Vitest für Seiten und Matrix-Logik (erzwungene Ordnung); kein neues Playwright-Gerüst (S1-7).
- Alle Testläufe auf testbox über `tb-run`.
- Prüfzeit des Auftraggebers je Aufgabe wird erfragt und in `docs/nachweise/stufe-1-ist-aufwand.md`
  eingetragen (G5).

## 9. Dem Bauenden überlassen

- Paket- und Klassennamen innerhalb von `project.internal` und `project.http`.
- Aufteilung und Nummern der Migrationen.
- Ob Rollenzuordnung von Gruppen beim Löschen über Ereignis oder Fremdschlüssel läuft (7.5).
- Genaue Pfade unterhalb der in 7.6 genannten, Fehlerschlüssel und Katalogtexte.
- Gestaltung der Seiten im Rahmen der vorhandenen Web-App (keine neue UI-Bibliothek ohne Rückfrage).

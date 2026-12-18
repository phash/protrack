# S1-1a: Lokale Konten, Anmeldung, Sitzung, Gruppen – Entwurf

Stand: 2026-12-18. Paket S1-1a der Roadmap (Stufe 1, Größe M, Modul `identity` und Oberfläche, Konzept v3 §9).

## 1. Zweck

Stufe 1 hat das Ziel, dass das Team die Entwicklung von ProTrack in ProTrack führt. Dafür braucht jede
Person ein Konto, mit dem sie sich anmeldet, und Administratoren brauchen eine Oberfläche, um Konten und
Gruppen zu pflegen. S1-1a ist das erste Paket von Stufe 1 und legt dabei auch das Fundament für HTTP und
Sicherheit, auf dem S1-1b (Projekte, Rollen), S1-7 (REST-API, Tokens im Auftrag) und S1-9 (eigene
Instanz) aufbauen.

Nach G5 baut die KI, und der Auftraggeber prüft allein mit rund 5 Stunden je Woche. Der Entwurf hält den
Umfang deshalb knapp und in prüfbare Schritte geschnitten. S1-1a ist zudem eines der drei Pakete, an denen
die Wirkung der KI auf Routinearbeit gemessen wird (Roadmap §2, Kalibrierung).

## 2. Ausgangslage

- Schema `identity` (V0002): `app_user (id, login, display_name)`, `user_group (id, key)`,
  `group_member (group_id, user_id)`; Leseviews `v_identity_user_v1`, `v_identity_group_member_v1` (V0010).
  Veröffentlichte Views werden nie geändert; neue Spalten bleiben in den Tabellen oder kommen in `_v2`.
- Kein Webserver, keine Spring Security, kein Controller. `app` hängt nur an JDBC, Flyway, Modulith, Flowable.
- Web-App (`web/`): React 19, Vite, i18next mit Katalog `de`; kein Routing, kein API-Zugriff.
- Architekturtests: Tabellenbesitz folgt dem Migrationsordner (`TableOwnershipTest`), SQL nur in `internal`,
  Modulgrenzen (`ModuleBoundaryTest`), View-Verträge (`ViewContractTest`).

## 3. Ziele

1. Lokale Konten mit Anmeldename, Anzeigename, Passwort und Status (aktiv, gesperrt).
2. Anmeldung mit Anmeldename und Passwort; Sitzung serverseitig in PostgreSQL; Abmelden.
3. Konto entsteht per **Einladungslink**: Ein Administrator legt das Konto an und erzeugt den Link; er gibt
   ihn selbst weiter (E-Mail-Versand gibt es erst ab S1-8). Die eingeladene Person setzt über den Link ihr
   Passwort. Der Link gilt einmal und läuft ab.
4. Passwort vergessen: Ein Administrator erzeugt für ein bestehendes Konto einen neuen Link zum Setzen des
   Passworts (derselbe Mechanismus wie die Einladung).
5. Eigenes Passwort ändern (altes Passwort nötig).
6. Gruppen anlegen, umbenennen, löschen; Mitglieder hinzufügen und entfernen.
7. Konto sperren und entsperren; Sperren beendet sofort alle Sitzungen des Kontos.
8. Verwaltungsoberfläche für Konten und Gruppen, nur für Administratoren.
9. Erster Administrator beim ersten Start ohne Konten.
10. Alle Texte über den Übersetzungskatalog (Abnahmekriterium „Kein Text steht fest im Code“).

## 4. Nicht-Ziele

- Projekte, Rollen, Rechteschemata, Agentengrenze: S1-1b.
- OpenAPI, `If-Match`, Idempotenz, Tokens im Auftrag, `GET /api/v1/me` mit wirksamen Rechten, strenge
  Content Security Policy, Playwright-Gerüst: S1-7.
- E-Mail-Versand: S1-8.
- Audit-Log, Ratenbegrenzung, Einrichtungsassistent: S1-12.
- OIDC, Zwei-Faktor: Stufe 3. LDAP: nach 1.0.
- Konto löschen mit Pseudonymisierung: S4-8. In S1-1a wird ein Konto nur gesperrt, nie gelöscht.
- Selbstregistrierung.
- Englische Texte: Stufe 4.

## 5. Anti-Ziele

Was S1-1a scheitern ließe, auch wenn es technisch läuft:

- Eine selbst erfundene Kryptografie oder Sitzungsverwaltung neben Spring Security.
- Klartext-Passwörter oder Klartext-Einladungstoken in der Datenbank oder im Log (Ausnahme: der eine Link
  für den ersten Administrator, siehe 7.6).
- Ein gesperrtes Konto, das mit einer bestehenden Sitzung weiterarbeitet.
- Eine Verwaltungsoberfläche, die Nicht-Administratoren erreichen oder deren API sie aufrufen können.
- Ein Umfang, der S1-7 vorwegnimmt und dem Auftraggeber mehr Prüfzeit abverlangt als nötig.

## 6. Bauweisen

| Bauweise | Bewertung |
|---|---|
| **Spring Security, Sitzung serverseitig (gewählt)** | Bewährt, deckt CSRF, Sitzungsfixierung, Passwort-Hashing ab; passt zu „Sitzung für die Oberfläche“ (Konzept §10.1). |
| Eigenbau ohne Spring Security | Selbst erfundene Sicherheit, mehr Prüfaufwand und Risiko. Verworfen. |
| Externer Anmeldedienst (Keycloak) | OIDC ist Stufe 3; zusätzlicher Dienst im Betrieb. Verworfen. |
| JWT ohne Sitzung | Gesperrtes Konto lässt sich nicht sofort abmelden. Verworfen. |

Ablage der Sitzung:

| Variante | Bewertung |
|---|---|
| **Spring Session JDBC in PostgreSQL (gewählt)** | Übersteht Neustart und Update der eigenen Instanz (S1-9); Sitzungen eines Kontos gezielt beendbar; Cluster nach 1.0 vorbereitet. Kosten: zwei Tabellen, eine Abhängigkeit. |
| Im Speicher des Servers | Einfacher, aber jeder Neustart meldet alle ab. Verworfen. |

Entscheidungen im Chat am 2026-12-18 (MR, Auftraggeber): Einladungslink statt Einmalpasswort oder
Selbstregistrierung; Spring Security mit Sitzung in der Datenbank.

## 7. Entwurf

### 7.1 Datenmodell (Modul `identity`, neue Migrationen im Ordner `identity`)

- `app_user` erhält: `password_hash text NULL` (NULL, solange kein Passwort gesetzt ist), `status text NOT NULL`
  mit den Werten `invited`, `active`, `locked`, `is_admin boolean NOT NULL DEFAULT false`, `created_at`,
  `updated_at`. Anmeldename: eindeutig ohne Rücksicht auf Groß- und Kleinschreibung (Index auf `lower(login)`).
- `user_group` erhält `name text NOT NULL` (Anzeigename); `key` bleibt technischer Schlüssel und ist nach dem
  Anlegen unveränderlich.
- Neue Tabelle `password_link (id, user_id, token_hash, purpose, expires_at, used_at, created_by, created_at)`;
  `purpose` ist `invite` oder `reset`. Gespeichert wird nur ein Hash des Tokens (SHA-256 über 32 Zufallsbytes).
  Ein neuer Link für dasselbe Konto macht offene ältere Links ungültig.
- Sitzungstabellen von Spring Session JDBC (`spring_session`, `spring_session_attributes`) per Flyway im
  Ordner `identity`; das automatische Anlegen durch Spring Session ist abgeschaltet.
- Die Views `v_identity_user_v1` und `v_identity_group_member_v1` bleiben unverändert.

### 7.2 Regeln

- Passwort: mindestens 12 Zeichen, höchstens 64 Zeichen und 72 Byte UTF-8 (Grenze von bcrypt; Festlegung durch Claude im Plan); keine weiteren Zusammensetzungsregeln. Hash mit dem
  `DelegatingPasswordEncoder` von Spring (Vorgabe bcrypt, Präfix `{bcrypt}`), später ohne Bruch umstellbar.
- Einladungs- und Rücksetzlink: gültig 7 Tage, einmal nutzbar.
- Anmeldung nur mit Status `active`. Die Fehlermeldung verrät nicht, ob der Anmeldename existiert.
- Sitzung: Cookie `HttpOnly`, `SameSite=Lax`, `Secure` außerhalb der Entwicklung; Leerlauf-Ablauf 8 Stunden;
  neue Sitzungs-ID bei der Anmeldung.
- CSRF-Schutz für alle ändernden Anfragen (Cookie-Token, Kopfzeile `X-XSRF-TOKEN` aus der Oberfläche).
- Sperren und das Setzen eines Passworts über einen Link (Einladung oder Rücksetzen) beenden alle Sitzungen des
  Kontos, auch die der laufenden Anfrage. Ändert jemand sein eigenes Passwort, enden alle anderen Sitzungen des
  Kontos; die eigene läuft weiter und erhält eine neue Sitzungs-ID. (Nachtrag nach dem Bau, wie umgesetzt.)
- Der letzte aktive Administrator kann weder sich selbst das Admin-Kennzeichen entziehen noch gesperrt werden.
- Gruppe löschen entfernt ihre Mitgliedschaften; Konten bleiben.

### 7.3 Modulschnitt

- `identity` (öffentliche API): Abfrage „aktueller Benutzer“, Konto anlegen, sperren, entsperren, Admin
  setzen, Link erzeugen, Passwort über Link setzen, Passwort ändern, Gruppen pflegen. SQL nur in
  `identity.internal`.
- Die REST-Controller liegen im Fachmodul, dem sie gehören (hier `identity`, später `project` usw.), in einem
  eigenen Unterpaket; das Muster gilt für die folgenden Pakete. (Festlegung durch Claude.)
- Sicherheitskonfiguration (Spring Security, Spring Session, Fehlerbehandlung `problem+json`) in einem neuen
  Modul `org.protrack.web`; es nutzt nur die öffentliche API von `identity`. `ModuleBoundaryTest` wird um das
  Modul `web` erweitert. (Festlegung durch Claude.)

### 7.4 HTTP-Schnittstelle (`/api/v1`, JSON)

Nur, was Anmeldung und Verwaltung brauchen; S1-7 baut darauf auf, ohne die Pfade zu brechen.

| Methode und Pfad | Zweck | Zugriff |
|---|---|---|
| `POST /api/v1/session` | Anmelden | offen |
| `DELETE /api/v1/session` | Abmelden | angemeldet |
| `GET /api/v1/session` | Eigenes Konto (id, login, displayName, isAdmin) oder 401 | offen |
| `GET /api/v1/password-links/{token}` | Link prüfen, Anmeldename anzeigen | offen |
| `POST /api/v1/password-links/{token}` | Passwort über Link setzen | offen |
| `PUT /api/v1/session/password` | Eigenes Passwort ändern | angemeldet |
| `GET/POST /api/v1/admin/users`, `PATCH /api/v1/admin/users/{id}` | Konten auflisten, anlegen, Anzeigename/Status/Admin ändern | Administrator |
| `POST /api/v1/admin/users/{id}/password-links` | Einladungs- oder Rücksetzlink erzeugen; Antwort enthält die URL einmalig | Administrator |
| `GET/POST /api/v1/admin/groups`, `PATCH/DELETE /api/v1/admin/groups/{id}` | Gruppen | Administrator |
| `PUT/DELETE /api/v1/admin/groups/{id}/members/{userId}` | Mitgliedschaft | Administrator |

Fehler als `application/problem+json` mit einem Fehlerschlüssel, den die Oberfläche übersetzt.

### 7.5 Oberfläche

- Routing (React Router) mit den Seiten Anmelden, Passwort setzen (aus dem Link), Konto (Passwort ändern),
  Verwaltung → Konten, Verwaltung → Gruppen.
- Nicht angemeldet führt jede Seite außer Anmelden und Passwort setzen zur Anmeldung.
- Konten: Tabelle mit Anmeldename, Anzeigename, Status, Admin; Aktionen anlegen, sperren/entsperren,
  Admin an/aus, Link erzeugen. Der erzeugte Link erscheint einmal mit Kopierknopf und dem Hinweis, dass er
  nicht wieder angezeigt wird.
- Gruppen: Liste; Detail mit Mitgliedern, hinzufügen per Auswahl, entfernen.
- Alle Texte im Katalog `de`; Fehlerschlüssel der API haben Einträge im Katalog.
- Die vorhandene Gantt-Spikeseite bleibt ohne Anmeldung erreichbar: Sie zeigt nur erzeugte Beispieldaten,
  und die Playwright-Läufe `smoke`, `gantt` und `perf:gantt` (Nachweise zu ADR 0005 und G3) laufen weiter ohne
  Backend. Sie wird entfernt oder geschützt, sobald echte Planungsdaten kommen. (Festlegung durch Claude.)

### 7.5a Auslieferung und Ursprung

Oberfläche und API laufen auf demselben Ursprung; nur so tragen `SameSite=Lax` und das lesbare
`XSRF-TOKEN`-Cookie. In der Entwicklung leitet der Vite-Server `/api` an Spring Boot weiter. Wie die gebaute
Oberfläche im Betrieb ausgeliefert wird (durch Spring Boot oder einen vorgeschalteten Server), entscheidet
S1-9 mit dem Image; S1-1a legt sich nicht fest. `protrack.base-url` ist die öffentliche Adresse der
Oberfläche; ein Link lautet `<base-url>/passwort-setzen/<token>`. (Festlegung durch Claude.)

### 7.6 Erster Administrator

Maßgeblich ist, ob es einen **aktiven Administrator** gibt, nicht ob es Konten gibt; auf Datenbanken mit
Testdaten des Lastgenerators gibt es Konten, aber keinen Administrator. Fehlt beim Start ein aktiver
Administrator, legt `identity` das Konto `admin` (Administrator, Status `invited`) an, falls es noch nicht
existiert, und erzeugt einen neuen Einladungslink; ältere offene Links dieses Kontos werden ungültig. Der Link
steht als Warnung im Log. Damit erzeugt jeder Neustart ohne aktiven Administrator einen frischen Link, und
nach der Einrichtung keinen mehr. Ist der Name `admin` durch ein Konto ohne Admin-Kennzeichen belegt, bricht
der Start mit einer klaren Meldung ab. (Festlegung durch Claude.) Basis-URL aus der Einstellung
`protrack.base-url`. Der Einrichtungsassistent aus S1-12 ersetzt diesen Weg später.

### 7.7 Nachtrag im Konzept

Vor dem Code erhält Konzept §9 einen kurzen Nachtrag mit Verweis auf diesen Entwurf: Konten entstehen per
Einladungslink; Administratoren tragen bis S1-1b ein globales Admin-Kennzeichen, das später dem Recht
„verwalten“ auf Systemebene entspricht; Sitzung in PostgreSQL. Die Roadmap ändert sich nicht, weil Umfang und
Größe von S1-1a gleich bleiben. (Festlegung durch Claude.)

## 8. Prüfung

- Integrationstests gegen PostgreSQL (Testcontainers, wie in Stufe 0) für Konto, Link, Gruppen, Regeln aus 7.2.
- Sicherheitstests per MockMvc: ohne Sitzung 401; Nicht-Administrator 403 auf `/api/v1/admin/**`; CSRF fehlt
  → 403; gesperrtes Konto verliert die laufende Sitzung; Link zweimal oder nach Ablauf → abgelehnt; Fehler
  bei Anmeldung gleich für unbekannten Namen und falsches Passwort; letzter Administrator nicht sperrbar.
- Architekturtests bleiben grün (Tabellenbesitz, Modulgrenzen, View-Verträge).
- Oberfläche: Vitest-Tests der Seiten und des Routings; vollständige Ende-zu-Ende-Tests erst mit S1-7.
- Alle Testläufe auf testbox über `tb-run`.
- Prüfzeit des Auftraggebers je Aufgabe wird erfragt und in `docs/nachweise/` eingetragen (G5).

## 9. Dem Bauenden überlassen

- Paket- und Klassennamen innerhalb von `identity.internal` und `org.protrack.web`.
- Aufteilung der Migrationen auf Dateien und deren Nummern.
- Gestaltung der Seiten im Rahmen der vorhandenen Web-App (keine neue UI-Bibliothek ohne Rückfrage).
- Genaue Fehlerschlüssel und Katalogtexte.

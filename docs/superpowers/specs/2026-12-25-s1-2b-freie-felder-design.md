# S1-2b: Freie Felder – Entwurf

Stand: 2026-12-25. Paket S1-2b der Roadmap (Stufe 1, Größe M, Modul `workitem` und Oberfläche, Konzept v3 §4.3).
Festlegungen stammen von Claude im Auftrag „Pakete durchziehen“ (MR, Auftraggeber, 2026-12-25) und stehen dem
Auftraggeber zur Nachprüfung offen (E-S1-1).

## 1. Zweck

Teams halten eigene Angaben am Ticket fest (Kunde, Schweregrad, Abnahmedatum), ohne dass Code entsteht. S1-2b
liefert Felddefinitionen, ihre Bindung an Typen, geprüfte Werte in `work_item.custom` und den Wechsel eines
Feldtyps mit Probelauf. Filtern auf freien Feldern folgt mit S1-5, die Eingabe am Ticket mit S1-6a.

## 2. Ziele

1. Felder global (Administrator) oder je Projekt (Projektverwalter) anlegen, umbenennen, löschen.
2. Datentypen: Text, Zahl, Datum, Ja/Nein, Auswahl, Mehrfachauswahl, Benutzer.
3. Bindung an Typen mit Pflichtangabe, Standardwert und Position.
4. Werte beim Anlegen und Ändern eines Tickets prüfen, mit Historie je Feld.
5. Feldtyp wechseln als Migration mit Probelauf.
6. Verwaltung in der Oberfläche, global und je Projekt.

## 3. Nicht-Ziele

- Filtern, Sortieren, Suchtabellen: S1-5 und nach 1.0.
- Eingabe und Anzeige am Ticket: S1-6a.
- Berechnete Felder, Formeln, Felder mit eigener Sichtbarkeit, abhängige Auswahllisten: nach 1.0.
- Migration als Hintergrundauftrag: Sie läuft in S1-2b in einer Transaktion (7.5). Einen Worker gibt es erst mit S1-7.
- Vorlagen je Projektprofil: S2-9.

## 4. Anti-Ziele

- Ein Wert liegt in `custom`, der nicht zu Typ, Bindung oder Auswahl passt.
- Ein Feld eines Projekts erscheint in einem anderen Projekt.
- Ein Probelauf oder eine Fehlermeldung nennt Tickets, die der Benutzer nicht sehen darf.
- Eine Migration verliert Werte, ohne dass der Benutzer das vorher bestätigt hat.

## 5. Datenmodell (Modul `workitem`)

| Tabelle | Spalten |
|---|---|
| `field_definition` | `id`, `key`, `name`, `data_type`, `project_id` (leer = global), `validation jsonb`, `revision` |
| `field_option` | `id`, `field_id`, `name`, `position`, `archived` |
| `field_binding` | `type_id`, `field_id` (gemeinsamer Schlüssel), `project_id` (leer = in allen Projekten), `required`, `default_value jsonb`, `position` |

- Schlüssel wie bei Typen: eindeutig global und je Projekt, keine Überschneidung zwischen beiden, unveränderlich.
- Datentyp ist nur über die Migration (7.5) änderbar.
- `custom` bildet Feld-ID auf Wert ab. Leere Werte stehen nicht darin.

| Datentyp | Form in `custom` | Prüfung (optional) |
|---|---|---|
| `text` | Zeichenkette, höchstens 2 000 Zeichen | Höchstlänge |
| `number` | JSON-Zahl, höchstens 15 Stellen, davon 6 Nachkommastellen | kleinster und größter Wert |
| `date` | `JJJJ-MM-TT` | frühestes und spätestes Datum |
| `boolean` | `true` oder `false` | – |
| `select` | ID der Auswahl | – |
| `multi_select` | Liste von IDs ohne Dopplung, nach Position sortiert | – |
| `user` | ID des Kontos | – |

Reguläre Ausdrücke als Prüfung gibt es nicht: Ein Benutzer könnte damit den Server auslasten.

## 6. Regeln

### 6.1 Felder und Bindungen

- Ein Projektfeld lässt sich an Typen des Projekts und an globale Typen binden; an globalen Typen gilt es nur in
  seinem Projekt. Ein globales Feld lässt sich global nur vom Administrator binden, an Projekttypen auch vom
  Projektverwalter.
- Höchstens 50 Felder je Typ und Projekt.
- Lösen einer Bindung lässt Werte in den Tickets stehen, aber unsichtbar; erneutes Binden zeigt sie wieder.
- Löschen eines Felds nur, solange keine Bindung besteht und kein Ticket einen Wert dazu trägt.
- Eine benutzte Auswahl wird archiviert statt gelöscht: Bestehende Werte bleiben, neu wählen geht nicht.
  Benutzt ist sie auch, wenn nur ein Standardwert sie nennt. Archivierte Auswahlwerte lassen sich nicht umbenennen.

### 6.2 Werte

- Nur Felder, die am Typ des Tickets in seinem Projekt gebunden sind, sind lesbar und schreibbar. Ein unbekanntes und
  ein nicht gebundenes Feld antworten gleich.
- Beim Anlegen füllt der Standardwert ein fehlendes Feld. Danach muss jedes Pflichtfeld einen Wert haben.
- Beim Ändern gelten Pflicht und Prüfung nur für die mitgeschickten Felder. Bestehende Tickets bleiben nach einer
  neuen Pflichtangabe oder engeren Prüfung bearbeitbar.
- Ein Benutzerfeld nimmt nur Konten an, die das Ticket sehen dürfen. Verliert das Konto später die Sicht, bleibt der
  Wert stehen: Er ist eine Angabe, keine Verantwortung.
- Jedes geänderte Feld ergibt einen Historieneintrag `custom:<Feld-ID>`.
- Die Historie ist ein Protokoll: Einträge eines Felds bleiben am Ticket lesbar, auch wenn die Bindung später gelöst wird.
- Ein Standardwert, der nicht mehr passt (engere Prüfung, archivierte Auswahl, Konto ohne Sicht), füllt nicht. Ist das Feld
  Pflicht, verlangt das Anlegen einen Wert. Ein ausdrücklich leerer Wert bekommt keinen Standardwert.

### 6.3 Rechte

Wie bei Typen (S1-2a 7.5): global Administrator; im Projekt „verwalten“ oder Administrator. Werte schreiben braucht
„anlegen“ oder „bearbeiten“ am Ticket. Die Migration eines Projektfelds braucht „Migration starten“, die eines
globalen Felds den Administrator.

## 7. Umsetzung

### 7.1 Sperren

Die Reihenfolge ist in S1-3 fortgesetzt (Entwurf `2026-12-25-s1-3-workflows-design.md`, Abschnitt 7.3).

Schreiben von Werten sperrt die benutzten Felddefinitionen `FOR SHARE`, nach ID geordnet; Ändern von Prüfung,
Auswahl, Bindung und Migration sperrt sie `FOR UPDATE`. So entsteht kein Wert nach alter Regel.

Feste Reihenfolge, passend zu S1-2a Abschnitt 10: Typ, Felder nach ID, Zählerzeilen der Projekte nach Projekt-ID, dann
Sichtbarkeitsschema, Projekt, Stufe, Tickets. Anlegen und Ändern sperren die Felder also vor dem Ticket. Die Migration
sperrt nach dem Feld die Zählerzeilen aller Projekte mit Werten; sonst verklemmt sie sich mit Umhängen und Stufe setzen.


### 7.2 HTTP

- `GET/POST/PATCH/DELETE /admin/fields…`, `GET/POST/PATCH/DELETE /projects/{key}/fields…`, darunter `options`
- `PUT/DELETE …/work-item-types/{typeId}/fields/{fieldId}` (Bindung), `GET …/work-item-types/{typeId}/fields`
- `POST …/fields/{id}/migration/dry-run`, `POST …/fields/{id}/migration`
- Tickets: `fields` als Abbildung Feld-ID auf Wert in `POST`, `PATCH` und Antwort. In `PATCH` löscht `null` den Wert;
  fehlende Felder bleiben.

### 7.3 Oberfläche

Verwaltung → Felder und Projekteinstellungen → Felder: Liste, Anlegen, Auswahlwerte ordnen und archivieren, Bindungen
je Typ mit Pflicht, Standardwert und Position. Dialog „Datentyp ändern“ zeigt zuerst den Probelauf.

### 7.4 Umwandlungen

| Von | Nach | Regel |
|---|---|---|
| alle | `text` | Auswahl und Benutzer als Name, Mehrfachauswahl mit Komma getrennt |
| `text` | `number`, `date`, `boolean` | nur genau lesbare Werte (`1.5`, `2026-12-25`, `true`/`false`) |
| `text` | `select` | Name stimmt genau; fehlende Auswahlwerte legt die Migration auf Wunsch an, höchstens 200 |
| `select` | `multi_select` | Liste mit einem Wert |
| `multi_select` | `select` | nur bei genau einem Wert |

Alles andere ist nicht vorgesehen und wird abgelehnt.

„Name stimmt genau“ unterscheidet Groß- und Kleinschreibung, Leerraum und Unicode-Form: „rot“ und „Rot“ sind zwei
Auswahlwerte. Namen sind je Feld eindeutig, auch gegenüber archivierten Auswahlwerten; stimmt der
Name mit einer archivierten Auswahl überein, gilt diese.

### 7.5 Migration

- Der Probelauf ändert nichts. Er meldet: Zahl der Tickets mit Wert, umwandelbar, nicht umwandelbar, dazu bis zu 20
  Beispiele. Beispiele nennen nur Tickets, die der Benutzer sieht; die Zahlen zählen alle.
- Der echte Lauf verlangt die Angabe, was mit nicht umwandelbaren Werten geschieht: abbrechen oder leeren. Er nennt die
  erwartete Zahl nicht umwandelbarer Werte und die Zahl zu leerender Standardwerte aus dem Probelauf; weicht eine ab,
  bricht er ab.
- „Abbrechen“ betrifft nur Werte in Tickets. Entfallende Standardwerte nennt der Probelauf; eine eigene Wahl gibt es nicht.
- Fehlende Auswahlwerte legt er nur an, wenn ihr Name in einem Ticket steht, das der Benutzer sieht, oder in einem
  Standardwert. Sonst würde Text aus geschützten Tickets für alle sichtbar, die das Feld sehen. Werte mit solchen Namen
  gelten als nicht umwandelbar; der Bericht nennt nur ihre Zahl. Ein Administrator ohne Sicht auf Tickets legt also keine
  Namen aus Tickets an.
- Bewusst in Kauf genommen: Wer migrieren darf, kann einen vermuteten Text in ein sichtbares Ticket schreiben und an den
  Zahlen erkennen, ob er auch in einem unsichtbaren steht.
- Er sperrt nach den Zählerzeilen alle Tickets mit Wert, bevor er Historie schreibt. Konten sperrt der Fremdschlüssel der
  Historie, also zuletzt. Änderungen an Konten warten darauf nicht mehr (Abschnitt 9); die Reihenfolge bleibt als zweite
  Sicherung.
- Er läuft in einer Transaktion mit gesperrter Felddefinition, in Blöcken zu 1 000 Tickets. Er schreibt je geändertem
  Ticket Historie mit dem neuen Auslöser `field_migration` und erhöht dessen Revision.
- Die Zahlen des Probelaufs zählen auch unsichtbare Tickets. Das ist gewollt wie `inUse` bei Typen (S1-2a Abschnitt 10):
  Wer migrieren darf, muss wissen, wie viele Werte betroffen sind; Nummer, Titel, Stufe und Wert bleiben verborgen. Aufrufer
  ohne dieses Recht erfahren nie, ob ein Feld benutzt ist (`inUse` ist dann `null`).
- Grenze: 100 000 Tickets mit Wert. Darüber lehnt der Dienst ab, bis es einen Hintergrundauftrag gibt.
- Standardwerte werden mitgewandelt; ist einer nicht umwandelbar, wird er geleert und im Bericht genannt. Die
  Prüfung des Felds wird beim Wechsel zurückgesetzt.

## 8. Prüfung

- Jede Zeile der Datentyp-Tabelle mit gültigen, ungültigen und Randwerten; Zahlen verlieren keine Stellen.
- Projektfeld an globalem Typ in fremdem Projekt weder lesbar noch schreibbar.
- Jede Umwandlung einzeln; Probelauf und echter Lauf liefern dieselben Zahlen; Abbruch lässt alles unverändert.
- Gleichzeitig: Wert schreiben gegen Migration, gegen Archivieren einer Auswahl, gegen Lösen der Bindung.
- Probelauf durch einen Benutzer mit eingeschränkter Sicht nennt keine unsichtbaren Tickets.
- Oberfläche mit Vitest und einem Playwright-Fall; Rauchtest über REST.

## 9. Nachträge aus dem Bau (2026-12-25)

- **Bindungen sichert die Datenbank ab.** Ein Trigger in V0025 lehnt eine Bindung ab, deren Projekt nicht zu Feld und Typ
  passt. Sonst könnte ein Programmfehler ein Projektfeld in allen Projekten zeigen.
- **Ein Ticket wird je Transaktion nur einmal geschrieben.** Ein zweites `UPDATE` derselben Zeile sperrt über den
  Fremdschlüssel das Elternteil und verklemmt sich mit Umhängen und Stufe setzen. Der Fehler bestand seit S1-2a, wenn Titel
  und Beschreibung zugleich geändert wurden, und ist behoben. Umhängen sperrt außerdem den Typ jetzt zuerst.
- **Konten** sperrt `identity` jetzt `FOR NO KEY UPDATE`. Kontoänderungen schließen sich weiter gegenseitig aus, warten aber
  nicht mehr auf Vorgänge, die das Konto nur über einen Fremdschlüssel nennen (Historie, Tickets). Das verhinderte einen
  Sperrkreis mit Migration und Umhängen.
- **Zahlen** laufen in der ganzen Anwendung als `BigDecimal` durch JSON. Eine Zahl mit übergroßem Exponenten ergibt 400
  `request.invalid`.
- **Dauer der Migration:** 100 000 Tickets brauchten auf der testbox 10 bis 16 Sekunden, der Probelauf unter einer Sekunde. So
  lange warten Anlegen, Umhängen und Stufe setzen in den betroffenen Projekten und jede Änderung an Tickets mit Wert.
- **Bindungen haben keine Revision:** Ändern zwei Verwaltende dieselbe Bindung, gilt die letzte Änderung. Wechselt jemand
  anderes gleichzeitig den Datentyp, kann das Speichern einer Bindung den Standardwert leeren.
- **Für die Messung (E-G3-16):** Anlegen sperrt bis zu 50 Felddefinitionen `FOR SHARE`; `inUse` je Auswahl kostete bei 100 000
  Tickets und fünf Auswahlwerten rund 95 ms.
- **Offen bis S1-6a:**
  - Im Projekt gibt es keine Kontenliste. Ein Konto als Standardwert lässt sich dort behalten oder leeren, nicht wählen.
  - Wer „Migration starten“ hat, aber nicht „verwalten“, erreicht den Wechsel nur über die REST-Schnittstelle.
  - Fehler an Feldwerten nennen das Feld nicht.
  - Ist ein globales Feld nur an einen Projekttyp gebunden, zeigt die globale Verwaltung „verwendet“, aber nicht wo.
  - Ob Bindungen eine Revision bekommen, ist dann neu zu entscheiden. Bricht die Verbindung ab, bevor der Server einen
    Datentypwechsel begonnen hat, gibt die Oberfläche die Zuordnungen zu früh frei; ganz schließt das nur eine Revision.
  - Hinweise aus dem Rauchtest: Ein archivierter Auswahlwert als Standardwert eines Pflichtfelds füllt nicht, und die Dialoge
    warnen nicht davor. „Endgültig löschen“ ist zu stark, denn die Historie behält die Werte. Dialoge öffnen unter der Tabelle.
  - Wird eine Auswahl zu Text, zeigt die ältere Historie nur noch die IDs der Auswahlwerte.
- **Offen, älter als S1-2b:** Das Einlösen eines Passwortlinks sperrt erst den Link, dann das Konto; Sperren, Passwortwechsel und
  Ausstellen eines Links sperren umgekehrt. Treffen beide zusammen, bricht PostgreSQL eine Anfrage ab (durch Lesen gefunden,
  nicht nachgestellt).
- **Offen bis S1-7:**
  - Die Dienste für Felder und Bindungen kennen keinen Handelnden. Mit den Tokens müssen die Verwaltungspfade Agenten abweisen.
  - Der Server begrenzt die Größe eines Anfragekörpers nicht (gilt auch für Tickets und Typen).
  - Die Migration hat kein Zeitlimit; wartende Anfragen belegen währenddessen Datenbankverbindungen. Mit dem Worker ist zu
    entscheiden, ob sie zum Hintergrundauftrag wird.

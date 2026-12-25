# S1-3: Einfache Workflows – Entwurf

Stand: 2026-12-25. Paket S1-3 der Roadmap (Stufe 1, Größe G, Modul `workflow` und Oberfläche, Konzept v3 §5).
Festlegungen stammen von Claude im Auftrag „Pakete durchziehen“ (MR, Auftraggeber, 2026-12-25) und stehen dem
Auftraggeber zur Nachprüfung offen (E-S1-1).

## 1. Zweck

Jedes Ticket bekommt einen Status und lässt sich nur über erlaubte Übergänge weiterbewegen. Projekte passen Status und
Übergänge in einem Listen-Editor an oder wählen eine Vorlage.

## 2. Ziele

1. Workflow-Definitionen global (Administrator) und je Projekt („Workflow deployen“), mit unveränderlichen Versionen.
2. Vier Vorlagen: Einfach, Software, Bug, Freigabe.
3. Bindung: Projekt und Typ an eine Definition; ohne Bindung gilt die Vorgabe.
4. Status ab dem Anlegen eines Tickets; Übergang mit Bedingung, Revision und Historie.
5. Wiedereröffnen eines abgeschlossenen Tickets.
6. Listen-Editor in der Oberfläche, global und je Projekt.

## 3. Nicht-Ziele

- Bestehende Tickets auf eine neue Version oder Definition umstellen: S1-4. Sie bleiben auf ihrer Version.
- Status am Ticket anzeigen und ändern in der Oberfläche: S1-6a, Board S1-6b. Status in Listen und Filtern: S1-5.
- Freigaberegeln: S3-4. Timer, Aktionen, Fristen: S4-1. Grafischer Editor und Import von fremdem BPMN: S4.
- Verknüpfungen (`and`, `or`, `not`) in Bedingungen: nicht in 1.0 (E10).
- Status setzen am Ablauf vorbei: S1-11.

## 4. Anti-Ziele

- `status_id` ändert sich ohne den `StatusProjector` oder ohne erlaubten Übergang.
- Ein Ticket steht in einem Status, den seine Version nicht kennt, oder aus dem kein Ende erreichbar ist.
- Eine Bedingung führt etwas aus oder liest mehr als das Ticket und die Rollen des Handelnden.
- Eine gespeicherte Änderung wirkt unbemerkt auf laufende Tickets.
- Eine Antwort verrät ein unsichtbares Ticket.

## 5. Ausgangslage

Aus Stufe 0 stehen `WorkflowRuntime` (Variante B, ADR 0003), `StatusProjector`, Ausdrucksprüfer und `BpmnGenerator`. Es fehlen:
Modelle überleben keinen Neustart (`WorkflowModelRegistry` hält sie nur im Speicher), Namen, Verwaltung, Bindung, Rechte, REST.
Variante A bleibt als Messvariante im Code; angeboten wird nur B.

## 6. Regeln

### 6.1 Definition

- Eine Definition ist global oder gehört einem Projekt. Name 1 bis 100 Zeichen; Schlüssel wie bei Typen, unveränderlich.
- Speichern erzeugt eine neue Version. Versionen sind unveränderlich. Neue Tickets nehmen die neueste.
- Prüfregeln beim Speichern:
  - 2 bis 50 Status, höchstens 200 Übergänge; Schlüssel nach dem Muster der `StatusKey`, eindeutig.
  - Genau ein Startstatus, kein End-Status. Mindestens ein End-Status.
  - Von jedem Status ist ein End-Status erreichbar, und jeder Status ist vom Startstatus erreichbar. Bedingungen zählen dabei als
    erfüllbar.
  - Aus einem End-Status führt kein Übergang; dafür gibt es das Wiedereröffnen.
  - End-Status gehören zur Kategorie „erledigt“, alle anderen zu „offen“ oder „in Arbeit“.
  - Zwischen zwei Status darf es mehrere Übergänge geben. Ein Übergang auf denselben Status ist nicht erlaubt.
- Ein Status behält ID und Schlüssel über alle Versionen, ebenso die Eigenschaft „End-Status“. Name und Kategorie gehören zum
  Status, nicht zur Version: Sie ändern sich für alle Tickets sofort. Der Editor sagt das vor dem Speichern.
- Löschen einer Definition nur ohne Bindung und ohne Ticket. Die Vorgabe „Einfach“ ist nicht löschbar.

### 6.2 Bindung

- Je Projekt und Typ höchstens eine Bindung, dazu je globalem Typ eine globale. Es gilt: Projekt, sonst global, sonst die Vorgabe
  „Einfach“.
- Ein Projekt bindet globale und eigene Definitionen, global sind nur globale erlaubt.
- Eine geänderte Bindung gilt für neue Tickets und beim Wiedereröffnen. Der Editor nennt die Zahl der Tickets, die auf einer
  anderen Definition oder älteren Version bleiben; sie zählt auch unsichtbare Tickets (Ausnahme wie `inUse`, S1-2a Abschnitt 10).
- Wird ein Typ gelöscht, verschwinden seine Bindungen.

### 6.3 Übergang

- Braucht „Status ändern“ (`transition`) am Ticket, sonst 403; ein unsichtbares Ticket antwortet wie ein fehlendes.
- Der Aufrufer nennt den Übergang und die Revision des Ablaufs (`If-Match`). Der Ablauf hat eine eigene Revision; ein geänderter
  Titel stört ihn nicht.
- Geprüft wird unter der Sperre: Revision, Ausgangsstatus, Bedingung. Ablehnung mit Ursache:
  `workflow.transitionUnknown`, `workflow.transitionNotFromStatus`, `workflow.conditionNotMet`, je 409.
- Je Wechsel ein Historieneintrag `status` mit alter und neuer Status-ID, in derselben Transaktion.

### 6.4 Bedingung

Ein Vergleich oder eine Rollenprüfung, wie vom Ausdrucksprüfer erlaubt. Der Prüfer bleibt unverändert.

| Name | Wert |
|---|---|
| `field.priority` | 1 bis 5 oder leer |
| `field.owner`, `field.reporter` | ID des Kontos oder leer |
| `field.type` | Schlüssel des Typs |
| `field.has_description` | wahr, wenn die Beschreibung nicht leer ist |
| `field.cf_<schlüssel>` | freies Feld; `-` im Schlüssel wird `_`; Auswahl und Benutzer als ID, Mehrfachauswahl nicht verfügbar |
| `hasRole('<schlüssel>')` | globale Rolle, die der Handelnde im Projekt hat |

- Ein nicht gebundenes oder leeres Feld ist leer. Speichern lehnt unbekannte Felder, Mehrfachauswahl und unbekannte Rollen ab.
  Wird ein Feld später gelöscht oder wechselt es den Datentyp, bleibt die Version bestehen; der Vergleich ist dann nicht erfüllt.
- Zahlen mit Nachkommastellen vergleicht der Auswerter genau (`BigDecimal`); Literale bleiben ganzzahlig.
- `today()` rechnet in der Zeitzone `protrack.time-zone` (Vorgabe `Europe/Berlin`).
- Der Editor setzt Ausdrücke aus Feld, Vergleich und Wert zusammen. Umlaute sind in Literalen nicht möglich; Auswahlwerte stehen
  deshalb als ID darin.

### 6.5 Wiedereröffnen

- Nur aus einem End-Status, mit dem Recht „Status ändern“.
- Das Ticket beginnt in der neuesten Version der heute gebundenen Definition, im letzten Status vor dem Abschluss. Gibt es dessen
  Schlüssel dort nicht oder ist er ein End-Status, verlangt die Aktion einen Ziel-Status (409 `workflow.targetStatusRequired`).
- Wählt der Aufrufer selbst einen Ziel-Status, gilt dieser; End-Status sind nicht erlaubt.

### 6.6 Rechte

Global: Administrator. Im Projekt: Definitionen und Bindungen mit „Workflow deployen“ (`deploy_workflow`); das Admin-Kennzeichen
reicht dort nicht. Lesen: „ansehen“. Agenten sind durch `agentBlocked` ausgeschlossen; Übergänge dürfen sie mit „Status ändern“.

## 7. Umsetzung

### 7.1 Datenmodell (Modul `workflow`)

| Tabelle | Änderung |
|---|---|
| `workflow_definition` | neu: `project_id` (leer = global), `name`, `is_fixed`, `revision`; Schlüssel eindeutig global und je Projekt |
| `workflow_definition_version` | neu: `created_at`, `created_by` |
| `workflow_status` | neu: `name` |
| `workflow_binding` | neu: `type_id`, `project_id` (leer = global), `definition_id` |
| `work_item_workflow` | neu: `last_open_status_id` (leer, solange nie abgeschlossen); schreibt nur der `StatusProjector` |

- V0026 legt die Definition „Einfach“ mit festen IDs an und gibt vorhandenen Tickets ohne Ablauf deren Startstatus.
- Die Views `v_workflow_item_v1` und `v2` bleiben unverändert.
- **BPMN ist die einzige Quelle einer Version.** `BpmnGenerator` schreibt Name, Kategorie, Reihenfolge und Bedingung als Attribute im
  Namensraum `protrack`; `BpmnReader` liest genau diese Form zurück, ohne DTD und externe Entitäten. Bedingungen gelangen nie als
  Ausdruck in die Engine.
- Die Registry lädt eine unbekannte Version aus der Datenbank. Nur Unveränderliches bleibt im Speicher.

### 7.2 Module

`workflow` hängt von `workitem` und `project` ab, nicht umgekehrt. `workitem` bekommt dafür:

- Ereignis `WorkItemCreated` (Ticket, Projekt, Typ), synchron in der Transaktion des Anlegens; `workflow` startet darin den Ablauf.
  Scheitert das, scheitert das Anlegen.
- Ereignis `WorkItemTypeDeleting`; `workflow` entfernt seine Bindungen.
- `WorkItemGate`: Ticket mit Rechteprüfung lesen und gegen Umhängen, Stufenwechsel und Feldänderung sperren.
- `WorkItemHistory`: Eintrag für den Statuswechsel schreiben.

Das Ticket-JSON nennt den Status nicht; er hat eine eigene Adresse und eine eigene Revision.

### 7.3 Sperren

Reihenfolge an die aus S1-2b angehängt: … Tickets (beim Übergang `FOR SHARE`), Ablaufzeile `FOR UPDATE`, zuletzt über die Historie das
Konto. Speichern einer Definition sperrt die Definition `FOR UPDATE`; Binden und Löschen ebenso. Anlegen und Wiedereröffnen lesen
Bindung und Version unter `FOR SHARE` der Definition.

### 7.4 HTTP

- `GET/POST /admin/workflows`, `GET/PUT/DELETE /admin/workflows/{id}`, dasselbe unter `/projects/{key}/workflows`
- `GET …/workflow-templates`
- `GET …/workflow-bindings`, `PUT/DELETE …/workflow-bindings/{typeId}`
- `GET /projects/{key}/work-items/{number}/workflow`: Status, Revision (`ETag`), Übergänge mit `available`, `canReopen`
- `POST …/workflow/transitions` mit `{transition}`, `POST …/workflow/reopen` mit `{targetStatus?}`, beide mit `If-Match`

`PUT` einer Definition trägt das ganze Modell und verlangt `If-Match`. Ein unverändertes Modell erzeugt keine Version.

### 7.5 Oberfläche

Verwaltung → Workflows und Projekteinstellungen → Workflows: Liste, Anlegen aus Vorlage oder Kopie, Editor mit einer Liste der
Status (Name, Kategorie, Start, Ende, Reihenfolge) und einer Liste der Übergänge je Status (Name, Ziel, Bedingung). Regelverstöße
stehen am betroffenen Eintrag. Dazu die Zuordnung je Typ. Schlüssel entstehen aus dem Namen und sind danach fest.

### 7.6 Vorlagen

| Vorlage | Status (E = Ende) |
|---|---|
| Einfach | Offen, In Arbeit, Erledigt (E) |
| Software | Offen, In Arbeit, Review, Erledigt (E), Verworfen (E) |
| Bug | Neu, Bestätigt, In Arbeit, Review, Behoben (E), Abgelehnt (E) |
| Freigabe | Entwurf, In Prüfung, Freigegeben (E), Abgelehnt (E) |

Übergänge führen vorwärts, aus „In Arbeit“, „Review“ und „In Prüfung“ auch eine Stufe zurück; „Verworfen“ und „Abgelehnt“ sind aus
jedem offenen Status erreichbar, bei „Freigabe“ nur aus „In Prüfung“. Freigaberegeln ergänzt S3-4.

## 8. Prüfung

- BPMN: Jedes erlaubte Modell kommt nach Schreiben und Lesen gleich zurück; fremdes, kaputtes und feindliches XML wird abgewiesen.
- Jede Prüfregel aus 6.1 einzeln. Neustart: Ein Ticket mit alter Version lässt sich weiterbewegen.
- Übergang gegen Übergang, gegen Umhängen, Stufenwechsel, Feldänderung und Speichern der Definition, deterministisch.
- Anlegen gegen neue Version, geänderte Bindung und Löschen der Definition.
- Rechte je Pfad als Tabelle; unsichtbares Ticket auf jedem Pfad wie ein fehlendes.
- `PATCH` am Ticket kann keines der geschützten Felder aus Konzept 5.2 schreiben.
- Rauchtest über REST und Editor im Browser gegen einen echten Server.

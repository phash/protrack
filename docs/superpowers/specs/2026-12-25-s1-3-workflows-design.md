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
  - Namen enthalten keine Zeichen, die XML 1.0 nicht tragen kann.
  - Zwischen zwei Status darf es mehrere Übergänge geben. Ein Übergang auf denselben Status ist nicht erlaubt.
- Ein Status behält ID und Schlüssel über alle Versionen, ebenso die Eigenschaft „End-Status“. Name und Kategorie gehören zum
  Status, nicht zur Version: Sie ändern sich für alle Tickets sofort. Der Editor sagt das vor dem Speichern. Auch eine reine
  Umbenennung erzeugt eine neue Version und ändert in derselben Transaktion die Statuszeile; verglichen wird mit der neuesten Version.
- Löschen einer Definition nur ohne Bindung und ohne Ticket. Die Vorgabe „Einfach“ ist nicht löschbar.

### 6.2 Bindung

- Je Projekt und Typ höchstens eine Bindung, dazu je globalem Typ eine globale. Es gilt: Projekt, sonst global, sonst die Vorgabe
  „Einfach“.
- Ein Projekt bindet globale und eigene Definitionen, global sind nur globale erlaubt.
- Eine geänderte Bindung gilt für neue Tickets und beim Wiedereröffnen. Der Editor nennt je Projekt und Typ die Zahl der
  offenen Tickets, die auf einer anderen Definition oder älteren Version bleiben; sie zählt auch unsichtbare Tickets (Ausnahme wie
  `inUse`, S1-2a Abschnitt 10). Zu globalen Definitionen nennt der Projektpfad keine Nutzung, sie verriete andere Projekte.
- Wird ein Typ gelöscht, verschwinden seine Bindungen.

### 6.3 Übergang

- Braucht „Status ändern“ (`transition`) am Ticket, sonst 403; ein unsichtbares Ticket antwortet wie ein fehlendes.
- Der Aufrufer nennt den Übergang und die Revision des Ablaufs (`If-Match`). Der Ablauf hat eine eigene Revision; ein geänderter
  Titel stört ihn nicht.
- Geprüft wird unter der Sperre: Revision, Ausgangsstatus, Bedingung. Ablehnung mit Ursache:
  `workflow.transitionUnknown`, `workflow.transitionNotFromStatus`, `workflow.conditionNotMet`, je 409.
- Je Wechsel ein Historieneintrag `status`, alt und neu als `{id, name}`, in derselben Transaktion. So bleibt der Eintrag lesbar,
  wenn die Definition gelöscht ist.
- `available` ist nur wahr, wenn Recht und Bedingung erfüllt sind; `canReopen` nur mit dem Recht. Reine Leser sehen beides falsch.

### 6.4 Bedingung

Ein Vergleich oder eine Rollenprüfung, wie vom Ausdrucksprüfer erlaubt. Der Prüfer bleibt unverändert.

| Name | Wert |
|---|---|
| `field.priority` | 1 bis 5 oder leer |
| `field.owner`, `field.reporter` | ID des Kontos oder leer |
| `field.type` | Schlüssel des Typs |
| `field.has_description` | wahr, wenn die Beschreibung nicht leer ist; nur Leerraum zählt als leer, wie bei Textfeldern |
| `field.cf_<schlüssel>` | freies Feld; `-` im Schlüssel wird `_`; Auswahl und Benutzer als ID, Mehrfachauswahl nicht verfügbar |
| `hasRole('<schlüssel>')` | globale Rolle, die der Handelnde im Projekt hat |

- Eine globale Definition nennt nur globale Felder, eine des Projekts globale und eigene.
- Dieselbe Prüfung läuft beim Speichern und unmittelbar vor jeder Auswertung: Jedes genannte Feld gibt es im Geltungsbereich, und
  Vergleich und Gegenwert passen zu seinem heutigen Datentyp. Beim Speichern lehnt sie ab, ebenso unbekannte Rollen. Bei der
  Auswertung ist die Bedingung dann nicht erfüllt, gleich mit welchem Vergleichszeichen.
- Ein vorhandenes Feld, das am Typ nicht gebunden ist oder keinen Wert hat, ist leer; dann gelten `== null` und `!= Wert`.

| Datentyp | Vergleiche | Gegenwert |
|---|---|---|
| Text, Auswahl, Benutzer, Typ | `==`, `!=` | Textliteral, `null` (Auswahl und Benutzer: UUID) |
| Zahl, Priorität | alle | Ganzzahl; `null` nur mit `==`, `!=` |
| Ja/Nein | `==`, `!=` | `true`, `false`, `null` |
| Datum | alle | `today()`; `null` nur mit `==`, `!=`; oder `daysBetween(…)` gegen Ganzzahl |

- Eine ID gilt nur, solange sie etwas bezeichnet: Bei Auswahl muss die Option zum Feld gehören (auch archiviert), bei Benutzer das Konto
  bestehen. Ein Textfeld nimmt kein Literal in Form einer UUID an. Sonst würde `!=` nach einem Wechsel des Datentyps für jedes Ticket
  wahr. Nicht abgedeckt: Ein gelöschtes und mit gleichem Schlüssel und Datentyp neu angelegtes Feld erfüllt alte Bedingungen wieder.
  Ebenso ändern zwei Wechsel nacheinander den Text selbst („1.0“ wird über Zahl zu „1“), und ein Vergleich mit dem alten Text folgt
  dem nicht.
- Vergleiche, deren Ergebnis sich nie ändert, werden abgelehnt: leere Textliterale (leerer Text ist `null`), `field.type` und
  `field.has_description` gegen `null`, `field.priority` mit `==` oder `!=` gegen eine Zahl außerhalb von 1 bis 5.
- `hasRole` zählt die Mitgliedschaft über eine Gruppe, unabhängig von den Rechten der Rolle; beim Agenten die Rollen seines
  Auftraggebers, beim System keine. Eine gelöschte Rolle macht die Prüfung falsch.
- Zahlen mit Nachkommastellen vergleicht der Auswerter genau (`BigDecimal`); Literale bleiben ganzzahlig.
- `today()` rechnet in der Zeitzone des Projekts.
- Der Editor setzt Ausdrücke aus Feld, Vergleich und Wert zusammen. Umlaute und die Zeichen `'`, `\`, `[`, `]` sind in
  Literalen nicht möglich und werden dort abgewiesen; Auswahlwerte stehen deshalb als ID darin.

### 6.5 Wiedereröffnen

- Nur aus einem End-Status, mit dem Recht „Status ändern“.
- Das Ticket beginnt in der neuesten Version der heute gebundenen Definition, im letzten Status vor dem Abschluss. Gibt es dessen
  Schlüssel dort nicht, ist er ein End-Status oder fehlt der letzte offene Status, verlangt die Aktion einen Ziel-Status (409 `workflow.targetStatusRequired`).
- Wählt der Aufrufer selbst einen Ziel-Status, muss es der letzte offene Status sein oder einer, der vom Startstatus aus über
  Übergänge erreichbar ist, deren Bedingungen für ihn und dieses Ticket gerade erfüllt sind. Sonst ließe sich eine Bedingung durch
  Schließen und Wiedereröffnen umgehen. Der Startstatus ist immer erlaubt, ein End-Status nie (409 `workflow.targetStatusInvalid`).
- Der letzte offene Status gilt ohne Prüfung seiner Bedingungen, auch wenn inzwischen eine neue Version oder Definition gilt (Konzept
  5.5). Verschärft jemand den Workflow, kann ein vorher begonnenes Ticket so in einem nun geschützten Status weiterlaufen, wie ein
  offenes Ticket auf der alten Version auch.
- Die Antwort nennt die erlaubten Ziele (`reopenTargets`), leer ohne das Recht oder bei einem offenen Ticket.

### 6.6 Rechte

Global: Administrator. Im Projekt: Definitionen und Bindungen mit „Workflow deployen“ (`deploy_workflow`); das Admin-Kennzeichen
reicht dort nicht. Lesen: „ansehen“. Agenten sind durch `agentBlocked` ausgeschlossen; das
prüft der Dienst, deshalb nennt jede schreibende Methode den Handelnden. Übergänge dürfen sie mit „Status ändern“.

## 7. Umsetzung

### 7.1 Datenmodell (Modul `workflow`)

| Tabelle | Änderung |
|---|---|
| `workflow_definition` | neu: `project_id` (leer = global), `name`, `is_fixed`, `revision`; Schlüssel eindeutig global und je Projekt |
| `workflow_definition_version` | neu: `created_at`, `created_by` |
| `workflow_status` | neu: `name` |
| `workflow_binding` | neu: `type_id`, `project_id` (leer = global), `definition_id` |
| `work_item_workflow` | neu: `last_open_status_id`, nur gesetzt, solange das Ticket in einem End-Status steht |

- `last_open_status_id` schreibt nur der `StatusProjector`, in derselben Anweisung wie `status_id`: Von offen nach Ende setzt er den
  bisherigen Status, von Ende nach Ende behält er ihn, bei jedem Wechsel in einen offenen Status leert er ihn. Fremdschlüssel mit
  `ON DELETE RESTRICT`, Teilindex auf gesetzte Werte.
- Bindungen sichern zwei Teilindizes (global, je Projekt) und ein Trigger wie `field_binding_scope` gegen fremde Projekte.
- V0026 legt die Definition „Einfach“ mit festen IDs an und gibt vorhandenen Tickets ohne Ablauf deren Startstatus, gelesen über
  `v_workitem_item_v1`. Kein solches Ticket hat eine Agile-Zeile; `StatusProjected` ist deshalb nicht nötig.
- `name` wird für vorhandene Zeilen aus `key` gefüllt und danach Pflicht; `created_by` darf leer sein. Das Schlüsselmuster der
  Definition prüft der Dienst, nicht die Datenbank, weil Messdaten andere Schlüssel tragen.
- Eine Version mit leerem oder unlesbarem BPMN macht die Liste nicht unlesbar: Der Eintrag erscheint ohne Modell.
- Die Views `v_workflow_item_v1` und `v2` bleiben unverändert.
- **BPMN ist die Quelle für Aufbau, Reihenfolge, Übergänge und Bedingungen einer Version.** Für Name und Kategorie eines Status gilt
  `workflow_status`; das BPMN hält nur den Stand beim Speichern fest. Es trägt eine Formatversion (`protrack:format="1"`). `BpmnGenerator` schreibt Name und Kategorie als Attribute, die Bedingung als Element und die Reihenfolge über die Stellung im Dokument, im
  Namensraum `protrack`; `BpmnReader` liest genau diese Form zurück, ohne DTD und externe Entitäten. Bedingungen gelangen nie als
  Ausdruck in die Engine.
- Die Registry lädt eine unbekannte Version aus der Datenbank. Sie merkt sich den Aufbau; wer Name oder
  Kategorie ausgibt (`Workflows`, `TicketWorkflow`), liest sie aus `workflow_status`.

### 7.2 Module

`workflow` hängt von `workitem` und `project` ab, nicht umgekehrt. `workitem` bekommt dafür:

- Ereignis `WorkItemCreated` (Ticket, Projekt, Typ), synchron in der Transaktion des Anlegens; `workflow` startet darin den Ablauf.
  Scheitert das, scheitert das Anlegen. `workflow` hört mit `@Order(1000)`: Wer Teilzeilen anlegt, die `StatusProjected` pflegt
  (Board, S1-6b), hört mit kleinerem Wert, sonst bleibt seine Kopie leer.
- Ereignis `WorkItemTypeDeleting`; `workflow` entfernt seine Bindungen.
- `WorkItemGate`: Ticket mit Rechteprüfung lesen und gegen Umhängen, Stufenwechsel und Feldänderung sperren.
- `WorkItemHistory`: Eintrag für den Statuswechsel schreiben.

Das Ticket-JSON nennt den Status nicht; er hat eine eigene Adresse und eine eigene Revision.

### 7.3 Sperren

Reihenfolge aus S1-2b, fortgesetzt: Typ, …, Tickets (beim Übergang `FOR SHARE`), Definition, Ablaufzeile `FOR UPDATE`, zuletzt über die
Historie das Konto. Beim Anlegen eines Tickets ist das Konto schon vor der Definition gesperrt; das ist unschädlich, weil `identity`
Konten nur `FOR NO KEY UPDATE` sperrt.

- Binden und Lösen sperren zuerst den Typ `FOR UPDATE` (über `workitem`, wie beim Binden von Feldern), dann die Definition `FOR SHARE`.
- Anlegen hält den Typ schon `FOR SHARE`; Wiedereröffnen sperrt ihn `FOR SHARE` vor dem Ticket. Die Bindung wird erst nach der
  Typsperre gelesen und gilt damit bis zum Ende der Transaktion; danach die Definition `FOR SHARE`.
- Speichern und Löschen einer Definition sperren sie `FOR UPDATE`. Anlegen einer Definition sperrt die Tabelle gegen gleiche Schlüssel
  global und im Projekt, wie bei Feldern.
- Der Zuhörer von `WorkItemTypeDeleting` löscht nur Bindungen und sperrt keine Definition. Die Prüfung der Bedingungen sperrt nichts.

### 7.4 HTTP

- `GET/POST /admin/workflows`, `GET/PUT/DELETE /admin/workflows/{id}`, dasselbe unter `/projects/{key}/workflows`
- `GET …/workflow-templates`
- `GET …/workflow-bindings`, `PUT/DELETE …/workflow-bindings/{typeId}`
- `GET /projects/{key}/workflow-statuses`: `id`, `definitionId`, `key`, `name`, `category`, `isEnd`, `current` für alle im Projekt nutzbaren
  Definitionen und die seiner sichtbaren Tickets; Grundlage für Filter, Board und Anzeige (S1-5, S1-6a, S1-6b)
- `GET /admin/workflow-statuses`: dasselbe für alle globalen Definitionen; der Editor meidet damit Schlüssel früherer Status
- `GET /projects/{key}/workflow-roles`: Schlüssel und Name aller globalen Rollen, die eine Bedingung nennen darf
- `GET /projects/{key}/work-items/{number}/workflow`: Status, Revision (`ETag`), Übergänge mit `available`, `canReopen`, `reopenTargets`
- `POST …/workflow/transitions` mit `{transition}`, `POST …/workflow/reopen` mit `{targetStatus?}`, beide mit `If-Match`

`PUT` einer Definition trägt das ganze Modell und verlangt `If-Match`. Ein unverändertes Modell erzeugt keine Version.

### 7.5 Oberfläche

Verwaltung → Workflows und Projekteinstellungen → Workflows: Liste, Anlegen aus Vorlage oder Kopie, Editor mit einer Liste der
Status (Name, Kategorie, Start, Ende, Reihenfolge) und einer Liste der Übergänge je Status (Name, Ziel, Bedingung). Regelverstöße
stehen am betroffenen Eintrag. Dazu die Zuordnung je Typ. Wer das Projekt nicht ansehen darf
(Administrator ohne „ansehen“), sieht den Reiter nicht. Wer nur „Workflow ausrollen“ hat, erreicht in den Projekteinstellungen nur diesen
Reiter; das Projekt nennt dafür `canDeployWorkflows`. Der Editor fragt nach, bevor er ungespeicherte Änderungen verwirft. Schlüssel entstehen aus dem Namen und sind danach fest.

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

## 9. Hinweise für spätere Pakete

- S1-4: `WorkflowRuntime.migrate` kennt nur dieselbe Definition, schreibt keine Historie und nennt keinen Handelnden; das Umstellen sperrt
  das Ticket vor der Ablaufzeile.
- S1-4 außerdem: Tickets müssen auf Definitionen bleiben, die in ihrem Projekt nutzbar sind, sonst fehlen Status in `workflow-statuses`.
  Wer Tickets bewegt, geht über `TicketWorkflow`; `WorkflowRuntime.fire` und `availableTransitions` prüfen Bedingungen nicht gegen
  heutige Felder.
- S1-6a: In Projekten fehlt eine Liste der Konten; Bedingungen zu Benutzerfeldern kennen dort nur „ist leer“ und „ist nicht leer“.
  Browser-Zurück und Neuladen verwerfen einen offenen Workflow ohne Rückfrage.
  Kleinigkeiten in den Projekteinstellungen: Wer sich selbst „ansehen“ nimmt, behält die alte Seite mit Fehlerzeile; jede Änderung an
  Mitgliedern lädt den Abschnitt „Workflows“ neu; der Hinweis „Anfrage ist schon gesendet“ erscheint auch beim Neuladen nach 412 und
  wird nicht von jedem Screenreader angesagt.
- Offen ohne festes Paket: Wer einen Auswahlwert entfernt oder ein Feld umstellt, erfährt nicht, dass Bedingungen ihn nennen; die
  Übergänge bleiben zu. Neu speichern öffnet sie für neue und wiedereröffnete Tickets, für laufende erst das Umstellen (S1-4). `field.type` nimmt über REST auch unbekannte Schlüssel an, `!=` ist dann
  immer wahr. Die Prüfung eines Kontos liest alle Konten; bei vielen Konten durch eine gezielte Abfrage ersetzen.
- S1-7: `canDeployWorkflows` muss die Sperre für Agenten beachten; die Größe eines Anfragekörpers ist nicht begrenzt.
- Vor der ersten Auslieferung: Ein alter Server, der während V0026 weiterläuft, legt Tickets ohne Ablauf an, die danach nicht lesbar
  sind. Vor dem Aktualisieren ist er zu stoppen.
- S1-6b: Gleiche Statusschlüssel verschiedener Definitionen fallen im Board in eine Spalte; vor dem Bau klären.

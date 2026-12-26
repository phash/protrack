-- Tokens im Auftrag eines Menschen, ihr Zuschnitt und die Sperren je Projekt (S1-7, Spec 4.1, 4.2, 4.9; Besitzer: project).
-- Eine Zeile wird nie gelöscht, denn Historie und Kommentare verweisen darauf. Außer revoked_at ändert sich nichts.
-- token_hash ist der SHA-256 des Klartexts; bei 256 Bit Zufall genügt ein schneller Hash.
-- all_projects sagt ausdrücklich „alle“: Ein Token ohne Zeile in access_token_project und ohne dieses Kennzeichen wirkt nirgends.
-- Fristen stehen in Stunden: Ein Tag hinge an der Zeitzone der Sitzung.
CREATE TABLE access_token (
    id           uuid PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    name         text NOT NULL CONSTRAINT access_token_name_check CHECK (char_length(name) BETWEEN 1 AND 80),
    token_hash   bytea NOT NULL UNIQUE CONSTRAINT access_token_hash_check CHECK (octet_length(token_hash) = 32),
    all_projects boolean NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL,
    revoked_at   timestamptz NULL,
    CONSTRAINT access_token_validity_check
        CHECK (expires_at > created_at AND expires_at <= created_at + interval '2160 hours')
);

CREATE INDEX access_token_user_idx ON access_token (user_id);

CREATE TABLE access_token_project (
    token_id   uuid NOT NULL REFERENCES access_token (id) ON DELETE CASCADE,
    project_id uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    PRIMARY KEY (token_id, project_id)
);

-- Nur Aktionen außerhalb der harten Sperre (PermissionAction.agentBlocked), wie project_agent_limit.actions.
CREATE TABLE access_token_action (
    token_id uuid NOT NULL REFERENCES access_token (id) ON DELETE CASCADE,
    action   text NOT NULL CONSTRAINT access_token_action_check
        CHECK (action IN ('view', 'create', 'edit', 'transition', 'plan', 'set_baseline', 'close_version')),
    PRIMARY KEY (token_id, action)
);

-- Der Token wirkt in diesem Projekt nicht, bis die Zeile gelöscht wird.
CREATE TABLE project_token_block (
    project_id uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    token_id   uuid NOT NULL REFERENCES access_token (id) ON DELETE CASCADE,
    PRIMARY KEY (project_id, token_id)
);

-- Welche Tokens im Projekt gewirkt haben und wann zuletzt.
CREATE TABLE project_token_use (
    project_id   uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    token_id     uuid NOT NULL REFERENCES access_token (id) ON DELETE CASCADE,
    last_used_at timestamptz NOT NULL,
    PRIMARY KEY (project_id, token_id)
);

-- Für die späteste Nutzung je Token in der Tokenliste eines Kontos; der Schlüssel beginnt mit dem Projekt.
CREATE INDEX project_token_use_token_idx ON project_token_use (token_id);

-- Eine Zeile je Token, Projekt und Aktion, die Zuschnitt, Agentengrenze, Projektsperre, Widerruf, Ablauf und harte Sperre erlauben. Was der
-- Mensch user_id darf, steht hier nicht: Wer diese View liest, prüft es in derselben Anweisung. all_projects ergibt deshalb auch Projekte, die
-- der Mensch nicht sieht. „Ansehen“ gilt bei „nur lesen“ und „lesen und schreiben“ immer, auch wenn die Aktionsliste es nicht nennt.
-- Ohne Zeile in project_agent_limit gibt es nichts. Der Ablauf zählt ab der laufenden
-- Anweisung: now() bliebe beim Beginn der Transaktion stehen, und ein laufender Aufruf behielte seine Rechte.
CREATE VIEW v_project_token_grant_v1 AS
SELECT t.id AS token_id, t.user_id, l.project_id, a.action
  FROM access_token t
  JOIN access_token_action a ON a.token_id = t.id
 CROSS JOIN project_agent_limit l
 WHERE t.revoked_at IS NULL
   AND t.expires_at > statement_timestamp()
   AND (t.all_projects OR EXISTS (
           SELECT 1 FROM access_token_project tp WHERE tp.token_id = t.id AND tp.project_id = l.project_id))
   AND NOT EXISTS (SELECT 1 FROM project_token_block b WHERE b.project_id = l.project_id AND b.token_id = t.id)
   AND a.action IN ('view', 'create', 'edit', 'transition', 'plan', 'set_baseline', 'close_version')
   AND CASE l.mode
           WHEN 'read' THEN a.action = 'view'
           WHEN 'read_write' THEN a.action = 'view' OR l.actions IS NULL OR a.action = ANY (l.actions)
           ELSE false
       END;

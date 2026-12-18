-- Lokale Konten, Einladungs-/Reset-Links, Gruppenname (Besitzer: identity).
ALTER TABLE app_user
    ADD COLUMN password_hash text,
    ADD COLUMN status text NOT NULL DEFAULT 'invited' CHECK (status IN ('invited', 'active', 'locked')),
    ADD COLUMN is_admin boolean NOT NULL DEFAULT false,
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now();

CREATE UNIQUE INDEX app_user_login_lower_idx ON app_user (lower(login));

ALTER TABLE user_group ADD COLUMN name text;
UPDATE user_group SET name = key;
ALTER TABLE user_group ALTER COLUMN name SET NOT NULL;

CREATE TABLE password_link (
    id         uuid PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash text NOT NULL UNIQUE,
    purpose    text NOT NULL CHECK (purpose IN ('invite', 'reset')),
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    created_by uuid REFERENCES app_user (id),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX password_link_user_idx ON password_link (user_id);

-- Benutzer und Gruppen (Besitzer: identity).
CREATE TABLE app_user (
    id           uuid PRIMARY KEY,
    login        text NOT NULL UNIQUE,
    display_name text NOT NULL
);

CREATE TABLE user_group (
    id  uuid PRIMARY KEY,
    key text NOT NULL UNIQUE
);

CREATE TABLE group_member (
    group_id uuid NOT NULL REFERENCES user_group (id) ON DELETE CASCADE,
    user_id  uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    PRIMARY KEY (group_id, user_id)
);

CREATE INDEX group_member_user_idx ON group_member (user_id);

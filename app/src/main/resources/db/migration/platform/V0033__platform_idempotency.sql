-- Schlüssel wiederholbarer Aufrufe (S1-7, Spec 4.5; Besitzer: platform). Eine Zeile steht nur nach einem Erfolg da, geschrieben in dessen
-- Transaktion. Nie gespeichert sind Inhalte und der Schlüssel im Klartext: key_hash ist sein SHA-256, denn eine verletzte Bedingung schriebe
-- die Werte der Zeile ins Protokoll. fingerprint ist der SHA-256 der Anfrage, result verweist auf das Ergebnis (Nummer des Tickets oder ID
-- des Kommentars). owner_id ist je nach owner_kind ein Token oder ein Konto, ohne Fremdschlüssel, weil platform beide nicht kennt.
CREATE TABLE idempotency_key (
    owner_kind  text NOT NULL CONSTRAINT idempotency_key_owner_check CHECK (owner_kind IN ('human', 'agent')),
    owner_id    uuid NOT NULL,
    key_hash    bytea NOT NULL CONSTRAINT idempotency_key_hash_check CHECK (octet_length(key_hash) = 32),
    fingerprint bytea NOT NULL CONSTRAINT idempotency_key_fingerprint_check CHECK (octet_length(fingerprint) = 32),
    status      smallint NOT NULL CONSTRAINT idempotency_key_status_check CHECK (status BETWEEN 200 AND 299),
    result      text NOT NULL CONSTRAINT idempotency_key_result_check CHECK (char_length(result) BETWEEN 1 AND 36),
    expires_at  timestamptz NOT NULL,
    PRIMARY KEY (owner_kind, owner_id, key_hash)
);

CREATE INDEX idempotency_key_expires_idx ON idempotency_key (expires_at);

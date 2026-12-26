-- Stand der Anmeldedaten (S1-7, Spec 4.1; Besitzer: identity). Sperren, Einlösen eines Links und der eigene Passwortwechsel erhöhen ihn in
-- derselben Transaktion. Eine Sitzung merkt sich den Stand ihrer Anmeldung; ist er überholt, legt sie keine Tokens mehr an.
ALTER TABLE app_user ADD COLUMN credential_version bigint NOT NULL DEFAULT 0;

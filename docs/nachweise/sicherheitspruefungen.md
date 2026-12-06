# Sicherheitsprüfungen (15.1)

Menschliche Prüfung der sicherheitskritischen Teile vor dem Merge. Prüfer und Datum trägt der Mensch ein, der geprüft hat.

| Teil | Commit | Prüfer | Datum | Ergebnis |
|---|---|---|---|---|
| Ausdrucksprüfer | f905b3f | ausstehend | | Prüfung ausstehend (Aufgabe 27, Schritt 16); Korpus 41 Zeilen; Ergebnis „keine offene Umgehung" oder „Umgehung offen" trägt der Prüfer ein |
| Vererbung der Sichtbarkeit (Trigger) | cbcd402 | ausstehend | | Prüfung ausstehend (Aufgabe 8, Schritt 12); Prüfer liest V0006 und SecurityInheritanceIT und bestätigt die drei Ablehnungsregeln |
| StatusProjector | (Hash folgt im nächsten Commit) | ausstehend | | Prüfung ausstehend (Aufgabe 19, Schritt 12); Prüfer liest JdbcStatusProjector.kt, JdbcStatusProjectorTest, StatusWriteSiteTest und JdbcWorkflowModelRegistryTest |

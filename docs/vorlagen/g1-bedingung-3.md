# Vorlage zu E2: Bedingung (3) der Regel aus Konzept 5.5

> **Sachverhalt.** Variante A gilt nach 5.5 nur, wenn auch Bedingung (3) erfüllt ist: „der Migrationsauftrag für einfache Workflows [kennt] in A nicht mehr Fehlerfälle als in B". Anders als (1) und (2) ist (3) keine Messgröße. Der Plan zählt als Fehlerfall jeden unterscheidbaren Auslöser, der den Auftrag für ein Ticket scheitern oder blockieren lässt, belegt durch einen Test; einfache Workflows sind nach 5.5 solche ohne Timer und ohne asynchrone Aktion. Gemeinsam sind vier Fälle: Status fehlt im Ziel; Zuordnung zeigt auf fehlenden Status; Ticket wird während des Laufs geändert; Ziel gehört zu einer anderen Definition. Nur A hat einen fünften: Die Zeile verweist auf eine Instanz, die in der Engine fehlt. B hat bei einfachen Workflows keine Instanz und damit keinen eigenen Fall. Stand: A = 5, B = 4.
>
> **Folge.** Nach dieser Zählung ist (3) verletzt, und G1 lautet Variante B, gleich wie die Messung ausfällt. Das Ergebnis hängt an einem einzigen Fall. Die Regel selbst ändert der Plan nicht.
>
> **In jedem Fall.** Beide Varianten werden gebaut und bei 1 Mio. offenen Tickets vollständig gemessen (Roadmap S0-6a, S0-6b). ADR 0003 nennt alle drei Bedingungen mit Wert.
>
> **Zu entscheiden, vor der Annahme von ADR 0002:**
> (a) Die Zählung des Plans gilt. G1 lautet voraussichtlich B; die Messung belegt (1) und (2) und liefert die Werte für G3.
> (b) Gezählt werden die Ergebnisse, die der Betreiber unterscheidet (Blockerarten nach 5.8 und Fehler am einzelnen Ticket). Dann steht es bei einfachen Workflows gleich, (3) ist erfüllt, und die Messung von (1) und (2) entscheidet G1.
> (c) Der Auftraggeber fasst (3) im Konzept neu oder streicht sie. Das ist eine Änderung des abgeschlossenen Konzepts und braucht eine neue Konzeptfassung vor ADR 0002.
>
> **Empfehlung des Auftragnehmers:** (b) oder (c). Bei (a) entscheidet eine Zählung am Schreibtisch, was das Konzept durch Messung entscheiden will, und der Aufwand für Variante A dient nur noch dem Beleg. Wer A grundsätzlich ausschließen will, sollte das mit (a) ausdrücklich tun.
>
> **Antwort:** ( ) a  (x) b  ( ) c – 2026-12-06, MR (Auftraggeber) (Zusage im Chat, eingetragen durch Claude).

package org.protrack.project.internal

/**
 * Schlüssel von Rollen und Schemata: dieselbe Regel wie Gruppenschlüssel (`identity.internal.JdbcGroups.KEY`, Global
 * Constraints S1-1b). Hier nachgebildet, weil project von identity nur die öffentliche API nutzen darf.
 */
internal val KEY = Regex("^[a-z][a-z0-9-]{1,31}$")

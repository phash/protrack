package org.protrack.workitem

import java.util.UUID

interface WorkItemNumbers {
    /** Nächste Nummer im Projekt, beginnend bei 1. Atomar, lückenlos innerhalb festgeschriebener Transaktionen. */
    fun next(projectId: UUID): Long
}

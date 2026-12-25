package org.protrack.workflow

import java.util.UUID

interface WorkflowModelRegistry {
    /** Schreibt fehlende Zeilen für Definition, Version und Status und merkt sich das Modell für diesen Prozess.
     *  Vorhandene Zeilen (gleiche id) bleiben unverändert, auch key und bpmn_xml. Wiederholbar.
     *  Wirft InvalidWorkflowModelException bei CONDITION_REJECTED (Ausdrucksprüfer lehnt eine Bedingung ab, 5.2)
     *  und bei STATUS_ID_CHANGED (ein Status-Schlüssel trägt in einer früheren Version derselben Definition eine andere id). */
    fun register(
        model: WorkflowModel,
        bpmnXml: String,
    )

    /**
     * Aufbau der Version; eine in diesem Prozess unbekannte wird einmal aus der Datenbank gelesen und dann gemerkt. Name und Kategorie
     * der Status sind der Stand vom Speichern; wer sie ausgibt, liest die heutigen aus `workflow_status`. Wirft
     * IllegalStateException, wenn es die Version nicht gibt oder ihr BPMN unlesbar ist.
     */
    fun byVersion(definitionVersionId: UUID): WorkflowModel
}

enum class ModelRule { CONDITION_REJECTED, STATUS_ID_CHANGED }

/** [subject] = Schlüssel des Status oder der Transition. */
data class ModelViolation(
    val rule: ModelRule,
    val subject: String,
)

class InvalidWorkflowModelException(
    val violations: List<ModelViolation>,
) : RuntimeException("Invalid workflow model: $violations")

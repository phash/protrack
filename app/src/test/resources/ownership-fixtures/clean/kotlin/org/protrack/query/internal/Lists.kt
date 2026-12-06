package org.protrack.query.internal

val sql = "SELECT w.id FROM v_workitem_item_v1 w JOIN v_project_security_level_v1 s ON s.id = w.id"

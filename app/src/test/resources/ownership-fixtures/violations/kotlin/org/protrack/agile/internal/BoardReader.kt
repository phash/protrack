package org.protrack.agile.internal

val sql = """SELECT a.rank FROM work_item_agile a JOIN work_item w ON w.id = a.work_item_id"""

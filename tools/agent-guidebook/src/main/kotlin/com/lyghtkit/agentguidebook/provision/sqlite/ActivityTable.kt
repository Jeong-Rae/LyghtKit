package com.lyghtkit.agentguidebook.provision.sqlite

import org.jetbrains.exposed.v1.core.Table

internal object ActivityTable : Table("guidebook_activity") {
  val sessionId = text("session_id")
  val origin = text("origin")
  val at = text("occurred_at")
  val ids = text("guideline_ids")
}

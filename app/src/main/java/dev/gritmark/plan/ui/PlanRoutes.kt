package dev.gritmark.plan.ui

import kotlinx.serialization.Serializable

@Serializable object PlansRoute
@Serializable data class PlanEditRoute(val id: Long)
@Serializable data class PlanSessionEditRoute(val planId: Long, val id: Long = 0)
/** week 0 = the week containing today. */
@Serializable data class PlanWeekRoute(val planId: Long = 0, val week: Int = 0)
@Serializable object PlanImportRoute

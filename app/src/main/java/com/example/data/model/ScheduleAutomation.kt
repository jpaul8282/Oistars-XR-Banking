package com.example.data.model

/** Pure scheduling helpers for automatic due execution and skip-next occurrence calculations. */
object ScheduleAutomation {
  fun findDueAutoExecutableSchedules(
    schedules: List<ScheduledTransfer>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): List<ScheduledTransfer> = schedules.filter { sched ->
    sched.statusEnum == ScheduleStatus.ACTIVE &&
      sched.autoExecuteEnabled &&
      sched.nextRunEpochMs > 0L &&
      sched.nextRunEpochMs <= nowEpochMs
  }

  fun computeNextRunAfterSkip(
    schedule: ScheduledTransfer,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Long {
    val anchor = maxOf(schedule.nextRunEpochMs, nowEpochMs)
    return schedule.frequencyEnum.nextRunAfter(anchor)
  }

  fun isDueOrOverdue(
    schedule: ScheduledTransfer,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Boolean = schedule.statusEnum == ScheduleStatus.ACTIVE &&
    schedule.nextRunEpochMs > 0L &&
    schedule.nextRunEpochMs <= nowEpochMs
}

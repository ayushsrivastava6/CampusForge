const labels = {
  UNSPECIFIED: 'No preference',
  FLEXIBLE: 'Flexible',
  WEEKDAY_DAYTIME: 'Weekday daytime',
  WEEKDAY_EVENINGS: 'Weekday evenings',
  WEEKENDS: 'Weekends',
} as const

export type Schedule = keyof typeof labels

export function scheduleLabel(schedule: Schedule) {
  return labels[schedule]
}

export function ScheduleOptions() {
  return <>{Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</>
}

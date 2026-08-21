import { format, formatDistanceToNowStrict, isToday, isTomorrow, parseISO } from "date-fns";

/**
 * Display helpers.
 *
 * The API speaks in absolute instants (ISO-8601 with offset). Everything here
 * converts to the viewer's local time, which is the right default for a web
 * client — the backend separately reports the clinic timezone where that
 * distinction matters.
 */

export function dateTime(iso: string): string {
  return format(parseISO(iso), "d MMM yyyy 'at' h:mm a");
}

export function timeOnly(iso: string): string {
  return format(parseISO(iso), "h:mm a");
}

export function dayLabel(iso: string): string {
  const date = parseISO(iso);
  if (isToday(date)) return "Today";
  if (isTomorrow(date)) return "Tomorrow";
  return format(date, "EEEE d MMMM");
}

export function dateOnly(iso: string): string {
  return format(parseISO(iso), "d MMM yyyy");
}

/** For the hold countdown: "9 minutes" rather than a raw timestamp. */
export function relative(iso: string): string {
  return formatDistanceToNowStrict(parseISO(iso));
}

export function isoDate(date: Date): string {
  return format(date, "yyyy-MM-dd");
}

export function addDays(date: Date, days: number): Date {
  const copy = new Date(date);
  copy.setDate(copy.getDate() + days);
  return copy;
}

/** Turns SCREAMING_SNAKE enum values into readable text. */
export function humanise(value: string | null | undefined): string {
  if (!value) return "";
  return value
    .toLowerCase()
    .split("_")
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(" ");
}

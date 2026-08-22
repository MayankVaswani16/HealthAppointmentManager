import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useNavigate, useParams } from "react-router-dom";
import { CalendarX2, ChevronLeft, ChevronRight, Clock } from "lucide-react";
import clsx from "clsx";
import { api, errorCode, errorMessage } from "../../lib/api";
import { addDays, dayLabel, isoDate, timeOnly } from "../../lib/format";
import { Alert, Button, Card, CardHeader, Field, Select, Spinner, Textarea, Input } from "../../components/ui";

interface Slot {
  startsAt: string;
  endsAt: string;
  localTime: string;
  available: boolean;
}

interface DayAvailability {
  date: string;
  doctorOnLeave: boolean;
  leaveReason: string | null;
  slots: Slot[];
}

interface AvailabilityResponse {
  doctorId: string;
  doctorName: string;
  specialisation: string;
  slotDurationMin: number;
  timezone: string;
  days: DayAvailability[];
}

interface HoldResponse {
  appointmentId: string;
  startsAt: string;
  endsAt: string;
  holdExpiresAt: string;
  holdSecondsRemaining: number;
}

const WINDOW_DAYS = 7;

/**
 * Two-step booking, mirroring the backend contract.
 *
 * Step one holds the slot, which takes it off the market immediately. Only then
 * does the symptom form appear. Doing it the other way round means a patient can
 * spend five minutes writing up their symptoms and then be told the slot went —
 * which is precisely the experience the hold mechanism exists to prevent.
 */
export function BookAppointment() {
  const { doctorId } = useParams<{ doctorId: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [windowStart, setWindowStart] = useState(() => new Date());
  const [held, setHeld] = useState<HoldResponse | null>(null);
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [error, setError] = useState<string | null>(null);

  const [description, setDescription] = useState("");
  const [durationDays, setDurationDays] = useState("");
  const [severity, setSeverity] = useState("");
  const [conditions, setConditions] = useState("");
  const [medications, setMedications] = useState("");
  const [allergies, setAllergies] = useState("");
  const [reason, setReason] = useState("");

  const from = isoDate(windowStart);
  const to = isoDate(addDays(windowStart, WINDOW_DAYS - 1));

  const availability = useQuery({
    queryKey: ["availability", doctorId, from, to],
    queryFn: async () =>
      (await api.get<AvailabilityResponse>(`/availability/${doctorId}`, { params: { from, to } })).data,
    enabled: Boolean(doctorId),
  });

  // Live countdown on the hold. Purely presentational — the backend re-checks
  // expiry when confirming, so a stale clock here cannot let an expired hold
  // through.
  useEffect(() => {
    if (!held) return;
    const tick = () => {
      const remaining = Math.max(
        0,
        Math.floor((new Date(held.holdExpiresAt).getTime() - Date.now()) / 1000),
      );
      setSecondsLeft(remaining);
    };
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [held]);

  const holdSlot = useMutation({
    mutationFn: async (startsAt: string) =>
      (await api.post<HoldResponse>("/appointments/hold", { doctorId, startsAt })).data,
    onSuccess: (data) => {
      setHeld(data);
      setError(null);
    },
    onError: (err) => {
      const code = errorCode(err);
      if (code === "SLOT_ALREADY_TAKEN") {
        setError("Someone just took that slot. Pick another one below.");
      } else if (code === "PATIENT_DOUBLE_BOOKED") {
        setError("You already have an appointment at that time.");
      } else {
        setError(errorMessage(err, "Could not reserve that slot"));
      }
      // Whatever went wrong, the grid is now stale.
      queryClient.invalidateQueries({ queryKey: ["availability", doctorId] });
    },
  });

  const confirm = useMutation({
    mutationFn: async () =>
      (
        await api.post(`/appointments/${held!.appointmentId}/confirm`, {
          reasonForVisit: reason || undefined,
          symptoms: {
            description,
            durationDays: durationDays ? Number(durationDays) : undefined,
            severity: severity || undefined,
            existingConditions: conditions || undefined,
            currentMedications: medications || undefined,
            allergies: allergies || undefined,
          },
        })
      ).data,
    onSuccess: () => navigate("/appointments?booked=1"),
    onError: (err) => {
      const code = errorCode(err);
      setError(
        code === "HOLD_EXPIRED"
          ? "Your reservation expired. Please pick the slot again."
          : errorMessage(err, "Could not confirm the booking"),
      );
      if (code === "HOLD_EXPIRED") {
        setHeld(null);
        queryClient.invalidateQueries({ queryKey: ["availability", doctorId] });
      }
    },
  });

  const totalAvailable = useMemo(
    () =>
      (availability.data?.days ?? []).reduce(
        (sum, day) => sum + day.slots.filter((s) => s.available).length,
        0,
      ),
    [availability.data],
  );

  if (availability.isLoading) return <Spinner label="Loading availability" />;
  if (availability.isError) {
    return <Alert tone="error">{errorMessage(availability.error, "Could not load availability")}</Alert>;
  }

  const data = availability.data!;

  // ------------------------------------------------------------ step 2
  if (held) {
    const expiringSoon = secondsLeft <= 120;
    return (
      <div className="mx-auto max-w-2xl space-y-4">
        <Card>
          <CardHeader
            title="Tell us about your symptoms"
            subtitle={`${data.doctorName} - ${dayLabel(held.startsAt)} at ${timeOnly(held.startsAt)}`}
          />
          <div className="space-y-4 p-5">
            <Alert tone={expiringSoon ? "warning" : "info"}>
              <span className="inline-flex items-center gap-1.5">
                <Clock className="h-3.5 w-3.5" />
                {secondsLeft > 0 ? (
                  <>
                    This slot is reserved for you for{" "}
                    <strong>
                      {Math.floor(secondsLeft / 60)}:{String(secondsLeft % 60).padStart(2, "0")}
                    </strong>
                  </>
                ) : (
                  <>Your reservation has expired. Submitting will ask you to pick again.</>
                )}
              </span>
            </Alert>

            <Field
              label="What is bothering you?"
              required
              hint="Your own words are fine. Your doctor sees exactly what you write here."
            >
              <Textarea
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                rows={5}
                required
                placeholder="For example: throbbing headache on the right side, four times a week for the past month, worse in bright light."
              />
            </Field>

            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="How many days has this been going on?">
                <Input
                  type="number"
                  min={0}
                  value={durationDays}
                  onChange={(e) => setDurationDays(e.target.value)}
                  placeholder="14"
                />
              </Field>
              <Field label="How severe does it feel?">
                <Select value={severity} onChange={(e) => setSeverity(e.target.value)}>
                  <option value="">Prefer not to say</option>
                  <option value="MILD">Mild</option>
                  <option value="MODERATE">Moderate</option>
                  <option value="SEVERE">Severe</option>
                </Select>
              </Field>
            </div>

            <Field label="Existing conditions" hint="Optional">
              <Input value={conditions} onChange={(e) => setConditions(e.target.value)} placeholder="Diabetes, asthma" />
            </Field>
            <Field label="Current medications" hint="Optional">
              <Input value={medications} onChange={(e) => setMedications(e.target.value)} placeholder="Metformin 500mg" />
            </Field>
            <Field label="Allergies" hint="Optional">
              <Input value={allergies} onChange={(e) => setAllergies(e.target.value)} placeholder="Penicillin" />
            </Field>
            <Field label="Reason for visit" hint="A short summary for the schedule">
              <Input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Recurring headaches" />
            </Field>

            {error && <Alert tone="error">{error}</Alert>}

            <div className="flex justify-end gap-2 pt-1">
              <Button
                variant="secondary"
                onClick={() => {
                  setHeld(null);
                  setError(null);
                  queryClient.invalidateQueries({ queryKey: ["availability", doctorId] });
                }}
              >
                Choose another slot
              </Button>
              <Button
                onClick={() => confirm.mutate()}
                loading={confirm.isPending}
                disabled={description.trim().length === 0}
              >
                Confirm appointment
              </Button>
            </div>
          </div>
        </Card>
      </div>
    );
  }

  // ------------------------------------------------------------ step 1
  return (
    <div className="space-y-5">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold text-ink-900">{data.doctorName}</h1>
          <p className="mt-1 text-sm text-ink-500">
            {data.specialisation} &middot; {data.slotDurationMin} minute appointments &middot;{" "}
            times shown in your local timezone
          </p>
        </div>
        <Button variant="ghost" onClick={() => navigate("/doctors")}>
          Back to search
        </Button>
      </div>

      {error && <Alert tone="warning">{error}</Alert>}

      <div className="flex items-center justify-between">
        <Button
          variant="secondary"
          icon={<ChevronLeft className="h-4 w-4" />}
          disabled={windowStart <= new Date(new Date().setHours(0, 0, 0, 0))}
          onClick={() => setWindowStart(addDays(windowStart, -WINDOW_DAYS))}
        >
          Earlier
        </Button>
        <span className="text-sm text-ink-500">
          {totalAvailable} slot{totalAvailable === 1 ? "" : "s"} available this week
        </span>
        <Button
          variant="secondary"
          onClick={() => setWindowStart(addDays(windowStart, WINDOW_DAYS))}
        >
          Later
          <ChevronRight className="h-4 w-4" />
        </Button>
      </div>

      <div className="space-y-3">
        {data.days.map((day) => (
          <Card key={day.date}>
            <div className="flex items-center justify-between border-b border-ink-200 px-5 py-3">
              <h2 className="text-sm font-semibold text-ink-800">
                {dayLabel(`${day.date}T00:00:00Z`)}
              </h2>
              {day.doctorOnLeave && (
                <span className="inline-flex items-center gap-1.5 rounded-full border border-amber-500/25 bg-amber-500/12 px-2.5 py-0.5 text-xs font-medium text-amber-200">
                  <CalendarX2 className="h-3 w-3" />
                  On leave
                </span>
              )}
            </div>
            <div className="p-4">
              {day.doctorOnLeave ? (
                <p className="text-sm text-ink-500">
                  {day.leaveReason ? `Unavailable: ${day.leaveReason}` : "The doctor is unavailable this day."}
                </p>
              ) : day.slots.length === 0 ? (
                <p className="text-sm text-ink-500">No clinic hours on this day.</p>
              ) : (
                <div className="flex flex-wrap gap-2">
                  {day.slots.map((slot) => (
                    <button
                      key={slot.startsAt}
                      disabled={!slot.available || holdSlot.isPending}
                      onClick={() => holdSlot.mutate(slot.startsAt)}
                      className={clsx(
                        "rounded-lg border px-3 py-1.5 text-sm font-medium transition-colors",
                        slot.available
                          ? "border-brand-200 bg-brand-50 text-brand-700 hover:border-brand-400 hover:bg-brand-100"
                          : "cursor-not-allowed border-ink-200 bg-ink-100 text-ink-400 line-through",
                      )}
                      title={
                        slot.available
                          ? "Reserve this slot"
                          : new Date(slot.startsAt) <= new Date()
                            ? "This time has passed"
                            : "Already booked"
                      }
                    >
                      {timeOnly(slot.startsAt)}
                    </button>
                  ))}
                </div>
              )}
            </div>
          </Card>
        ))}
      </div>
    </div>
  );
}

import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { Search } from "lucide-react";
import { api } from "../../lib/api";
import { Button, Card, EmptyState, Input, Select, Spinner } from "../../components/ui";

interface DoctorSummary {
  id: string;
  fullName: string;
  specialisation: string;
  qualification: string | null;
  consultationFee: number;
  slotDurationMin: number;
  active: boolean;
}

interface Page<T> {
  content: T[];
  totalElements: number;
}

export function DoctorSearch() {
  const [nameInput, setNameInput] = useState("");
  const [specialisation, setSpecialisation] = useState("");
  // Applied separately from the input so typing does not fire a request per
  // keystroke; the search runs on submit.
  const [appliedName, setAppliedName] = useState("");

  const specialisations = useQuery({
    queryKey: ["specialisations"],
    queryFn: async () => (await api.get<string[]>("/doctors/specialisations")).data,
  });

  const doctors = useQuery({
    queryKey: ["doctors", specialisation, appliedName],
    queryFn: async () => {
      const { data } = await api.get<Page<DoctorSummary>>("/doctors", {
        params: {
          specialisation: specialisation || undefined,
          name: appliedName || undefined,
          size: 50,
        },
      });
      return data;
    },
  });

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-semibold text-ink-900">Find a doctor</h1>
        <p className="mt-1 text-sm text-ink-500">
          Search by specialisation or name, then pick an available slot.
        </p>
      </div>

      <Card className="p-4">
        <form
          className="flex flex-col gap-3 sm:flex-row"
          onSubmit={(e) => {
            e.preventDefault();
            setAppliedName(nameInput.trim());
          }}
        >
          <Select
            value={specialisation}
            onChange={(e) => setSpecialisation(e.target.value)}
            className="sm:w-56"
            aria-label="Specialisation"
          >
            <option value="">All specialisations</option>
            {(specialisations.data ?? []).map((s) => (
              <option key={s} value={s}>
                {s}
              </option>
            ))}
          </Select>
          <Input
            value={nameInput}
            onChange={(e) => setNameInput(e.target.value)}
            placeholder="Doctor name"
            className="flex-1"
            aria-label="Doctor name"
          />
          <Button type="submit" icon={<Search className="h-4 w-4" />}>
            Search
          </Button>
        </form>
      </Card>

      {doctors.isLoading ? (
        <Spinner label="Finding doctors" />
      ) : (doctors.data?.content.length ?? 0) === 0 ? (
        <Card>
          <EmptyState title="No doctors match that search">
            Try clearing the filters or choosing a different specialisation.
          </EmptyState>
        </Card>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2">
          {doctors.data!.content.map((doctor) => (
            <Card key={doctor.id} className="flex flex-col justify-between p-5">
              <div>
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <h2 className="font-semibold text-ink-900">{doctor.fullName}</h2>
                    <p className="text-sm text-brand-600">{doctor.specialisation}</p>
                  </div>
                  <span className="rounded-full bg-ink-100 px-2.5 py-0.5 text-xs font-medium text-ink-600">
                    {doctor.slotDurationMin} min
                  </span>
                </div>
                {doctor.qualification && (
                  <p className="mt-2 text-sm text-ink-500">{doctor.qualification}</p>
                )}
              </div>
              <div className="mt-4 flex items-center justify-between">
                <span className="text-sm text-ink-600">
                  {doctor.consultationFee > 0 ? `Rs ${doctor.consultationFee}` : "No fee listed"}
                </span>
                <Link to={`/doctors/${doctor.id}/book`}>
                  <Button variant="secondary">View slots</Button>
                </Link>
              </div>
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}

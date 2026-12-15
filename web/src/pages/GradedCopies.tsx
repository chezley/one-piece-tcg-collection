// The card page's graded copies (slabs): list, add, edit and remove them.
// Same screen as the graded section of CardDetailView.swift (iOS) and
// CardDetailScreen.kt (Android).
import { useState } from 'react';
import { GradeBadge } from '../components/ui';
import {
  GRADING_COMPANIES,
  addGradedCopy,
  editGrading,
  gradeLabel,
  gradeRawCopy,
  gradedEntryKey,
  parseGrade,
  formatGradeNumber,
  rawQuantityOf,
  setGradedQuantity,
  type Grading,
  type GradingCompany,
} from '../lib/grading';
import { printingLabel } from '../lib/printings';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';

export interface Draft {
  company: GradingCompany;
  companyName: string;
  grade: string;
  certNumber: string;
  blackLabel: boolean;
}

export const emptyDraft: Draft = { company: 'PSA', companyName: '', grade: '10', certNumber: '', blackLabel: false };

export const toDraft = (g: Grading): Draft => ({
  company: g.company,
  companyName: g.companyName ?? '',
  grade: formatGradeNumber(g.grade),
  certNumber: g.certNumber ?? '',
  blackLabel: !!g.blackLabel,
});

function fromDraft(d: Draft): Grading | null {
  const grade = parseGrade(d.grade);
  if (grade === null) return null;
  return { company: d.company, companyName: d.companyName, grade, certNumber: d.certNumber, blackLabel: d.blackLabel };
}

export function GradingForm({
  initial,
  submitLabel,
  rawCopies,
  onSubmit,
  onCancel,
}: {
  initial: Draft;
  submitLabel: string;
  /** Raw copies of the printing; when set, offers to grade one of them instead of adding a copy. */
  rawCopies?: number;
  onSubmit: (grading: Grading, fromRaw: boolean) => void;
  onCancel: () => void;
}) {
  const [d, setD] = useState(initial);
  const [fromRaw, setFromRaw] = useState(false);
  const grading = fromDraft(d);
  const update = (patch: Partial<Draft>) => setD((x) => ({ ...x, ...patch }));
  return (
    <form
      className="graded-form"
      onSubmit={(e) => {
        e.preventDefault();
        if (grading) onSubmit(grading, fromRaw);
      }}
    >
      <div className="row">
        <label className="select inline">
          <span>Company</span>
          <select value={d.company} onChange={(e) => update({ company: e.target.value as GradingCompany })}>
            {GRADING_COMPANIES.map((c) => (
              <option key={c} value={c}>
                {c === 'BGS' ? 'BGS (Beckett)' : c}
              </option>
            ))}
          </select>
        </label>
        {d.company === 'Other' && (
          <input className="search" placeholder="Company name" value={d.companyName} onChange={(e) => update({ companyName: e.target.value })} aria-label="Company name" />
        )}
        <label className="select inline">
          <span>Grade</span>
          <input
            inputMode="decimal"
            size={4}
            value={d.grade}
            onChange={(e) => update({ grade: e.target.value })}
            aria-label="Grade"
            aria-invalid={grading === null}
          />
        </label>
        {grading && gradeLabel(grading) && <span className="muted small">{gradeLabel(grading)}</span>}
      </div>
      <div className="row">
        <input className="search" placeholder="Cert number (optional)" value={d.certNumber} onChange={(e) => update({ certNumber: e.target.value })} aria-label="Certification number" />
        {d.company === 'BGS' && parseGrade(d.grade) === 10 && (
          <label>
            <input type="checkbox" checked={d.blackLabel} onChange={(e) => update({ blackLabel: e.target.checked })} /> Black Label
          </label>
        )}
        {!!rawCopies && (
          <label>
            <input type="checkbox" checked={fromRaw} onChange={(e) => setFromRaw(e.target.checked)} /> One of my raw copies
          </label>
        )}
      </div>
      {grading === null && <p className="muted small">Enter a grade from 1 to 10 (halves allowed, e.g. 9.5).</p>}
      <div className="row">
        <button type="submit" className="btn primary small" disabled={!grading}>
          {submitLabel}
        </button>
        <button type="button" className="btn small" onClick={onCancel}>
          Cancel
        </button>
      </div>
    </form>
  );
}

/** Graded copies of a card: the one printing being shown is where new slabs go. */
export function GradedCopies({ card, printing }: { card: Card; printing: string }) {
  const { owned, editCollection } = useStore();
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<string | null>(null);
  const entries = owned.filter((o) => o.grading && o.cardId === card.id);
  const raw = rawQuantityOf(owned, card.id, printing);
  return (
    <div className="graded">
      <div className="row">
        <span>Graded copies{entries.length > 0 && ` · ${entries.reduce((s, o) => s + o.quantity, 0)}`}</span>
        {!adding && (
          <button type="button" className="btn small" onClick={() => setAdding(true)}>
            Add graded
          </button>
        )}
      </div>
      {adding && (
        <GradingForm
          initial={emptyDraft}
          submitLabel="Add slab"
          rawCopies={raw}
          onCancel={() => setAdding(false)}
          onSubmit={(g, fromRaw) => {
            editCollection((o) => (fromRaw ? gradeRawCopy(o, card.id, g, printing) : addGradedCopy(o, card.id, g, printing)));
            setAdding(false);
          }}
        />
      )}
      {entries.length > 0 && (
        <ul className="graded-list">
          {entries.map((o) => {
            const key = gradedEntryKey(o);
            const g = o.grading!;
            if (editing === key) {
              return (
                <li key={key}>
                  <GradingForm
                    initial={toDraft(g)}
                    submitLabel="Save"
                    onCancel={() => setEditing(null)}
                    onSubmit={(next) => {
                      editCollection((list) => editGrading(list, key, next));
                      setEditing(null);
                    }}
                  />
                </li>
              );
            }
            return (
              <li key={key}>
                <GradeBadge grading={g} inline />
                <span className="muted small">
                  {[gradeLabel(g), o.printing ? printingLabel(o.printing, card) : null, g.certNumber ? `Cert ${g.certNumber}` : null, o.quantity > 1 ? `×${o.quantity}` : null]
                    .filter(Boolean)
                    .join(' · ')}
                </span>
                <button type="button" className="btn small" onClick={() => setEditing(key)}>
                  Edit
                </button>
                <button type="button" className="btn small" onClick={() => editCollection((list) => setGradedQuantity(list, key, o.quantity - 1))} aria-label={`Remove one ${g.company} slab`}>
                  Remove
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

import type { Txn } from "../types";

/**
 * A new Expense or Income needs a Description in the user's own words (ADR-0014), the same rule as
 * the phone's DescriptionRule. A Transfer already says what it is, and an edit is never blocked.
 */
export function needsDescription(txn: Pick<Txn, "type" | "description">, isNew: boolean): boolean {
  return isNew && (txn.type === "Expense" || txn.type === "Income") && txn.description.trim() === "";
}

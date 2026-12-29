import { describe, expect, it } from "vitest";
import { needsDescription } from "./description";

describe("needsDescription", () => {
  it("asks for one on a new Expense or Income", () => {
    expect(needsDescription({ type: "Expense", description: "" }, true)).toBe(true);
    expect(needsDescription({ type: "Income", description: "" }, true)).toBe(true);
    expect(needsDescription({ type: "Expense", description: "Masala dosa" }, true)).toBe(false);
  });

  it("doesn't count spaces as one", () => {
    expect(needsDescription({ type: "Expense", description: "   " }, true)).toBe(true);
  });

  it("leaves Transfers and edits alone", () => {
    expect(needsDescription({ type: "Transfer", description: "" }, true)).toBe(false);
    expect(needsDescription({ type: "Expense", description: "" }, false)).toBe(false);
  });
});

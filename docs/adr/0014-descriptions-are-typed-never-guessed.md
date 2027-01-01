---
status: accepted
---

# Descriptions are typed by the user, never guessed

A Transaction's Description doubles as the user's daily diary: what they ate, with whom, where. No Alert carries that, and a guess from past Transactions or the bank's merchant text hides that it is missing. So every new Expense and Income needs a Description the user typed, and auto-capture stops suggesting one: a Captured transaction shows its merchant, and its Description starts empty. This reverses the Suggested description and the Merchant rule's rename. The cost is typing for every payment, which we accept by asking for them all together once a day, in the Evening log, over whatever app is open.

## Considered Options

- **Offer past Descriptions as chips.** Faster, but it pulls every entry towards the same generic word ("Lunch").
- **Ask at each payment.** Freshest memory, but an interruption every time, and the user remembers the day's payments well enough that evening.
- **Predetermined descriptions under each Category** (breakfast, takeaway, Swiggy). Set aside, not rejected: a year of typed Descriptions will show which ones are worth having.

## Consequences

- The notification with Confirm and Not mine goes, because it saved a payment without asking for a Description. High confidence (ADR-0010) now only means the Category is picked in advance.
- Confirming several at once only includes Captured transactions the user has already described.
- A Merchant rule learns the type and Category, or a Transfer's other Account, and never a name.
- Transfers, Repeating transactions, imports, rows typed in the Sheet and edits to existing Transactions are not blocked by a missing Description.

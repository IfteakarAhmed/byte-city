# Design guide

**Who uses it:** a bank's fraud officer, in the morning after, with forty cases to review. They want to know in seconds: is the money safe, was anyone treated wrongly, what do I need to look at? It should feel like a calm, exact working tool for a bank. Not a marketing page, not a hacker screen.

## Look
Light, quiet and sharp. Colour means something about money, and nothing else is coloured.

| Token | Value | Use |
|---|---|---|
| `--page` | `#F4F6F5` | Page |
| `--surface` | `#FFFFFF` | Tables and panels |
| `--ink` | `#14211F` | Text |
| `--ink-2` | `#566461` | Secondary text |
| `--line` | `#DCE3E0` | Lines |
| `--action` | `#0B5D57` | Main button, links, selected item |
| `--frozen` | `#1F5FBF` | Money that is frozen |
| `--moving` | `#A85B00` | Money still moving, urgent |
| `--lost` | `#B3261E` | Cashed out, failed |
| `--safe` | `#2B7A3F` | Released, protected |

Use each state colour with its word, never alone. A state background is the same colour at 10%.

**Type:** Hind Siliguri for everything, because Bangla and Latin look like one family in it (`@fontsource/hind-siliguri`, 400, 500, 600, both subsets). IBM Plex Mono for account and transaction ids only. Body 15px, line height 1.55. Page title 24px, section title 17px, small text 13px and never smaller. Amounts use `font-variant-numeric: tabular-nums` and are right-aligned in tables.

**Shape:** radius 6px. Thin lines separate things. No shadows except on menus and dialogs. Spacing in steps of 4, with 24 between sections.

**Avoid:** gradients, glass, glow, emoji, purple, rounded pills everywhere, a row of identical big-number cards, a coloured stripe on the side of cards, icons in coloured circles, small capitals above titles, decorative charts.

## Layout
Left navigation, 220px: product name, then the pages, then the user. Header: page title, run selector with its status and city time. Content at most 1200px wide. Under 900px the navigation becomes a menu button and tables become lists. It must also be readable on a projector.

## Screens

**Sign in.** One small form, centred. Under it: "New bank? Ask to join." After signing up, a waiting page says who approves it and checks by itself every 5 seconds.

**Cases.** At the top, one line of plain text with the real numbers: "3,10,000 Tk reported. 2,04,000 frozen. 61,000 taken as cash. 3 people protected from a wrong freeze." Below it, a thin horizontal bar of the same money: frozen, moving, cash. Then tabs (All, Urgent, Unsure, Open, Closed) with counts, and a table: case, what happened, frozen of reported, banks, last step, time. Urgent first, then unsure, then newest. The whole row opens the case.

**Case.** In this order:
1. The sentence, 20px. This is the most important thing on the page. Next to it the status and outcome.
2. **Money map.** Our signature element, so give it the most care. Columns by step from left to right, one box per account with the bank's name, the masked id, and a bar that shows frozen, moving and gone. Lines between boxes are as thick as the amount, with the amount written on them. Cash is at the far right, in red. A bystander has a green outline and the word "Protected". Hover or focus a box to highlight its path and its steps. Draw it in SVG, no chart library. On a phone it becomes an indented list.
3. Left, **timeline:** city time, what we did, the result. A decision opens to show the reason in one sentence, each signal with its points, the rule with its quote, and the evidence ids. Right, a narrow column: what we were unsure about, freezes, linked cases, the caller's message, reply sent, LLM cost.
4. Button "This decision was wrong" on decisions, with a short note field.

**Freezes.** Table with a countdown for temporary ones.
**Notices.** List and a simple editor. Say what happens: "The AI uses this from its next answer. A notice can never allow a freeze."
**Documents.** List with the state (In force, Replaced, Not yet in force, No force) and a readable text page. Mark clearly that it is read only.
**Admin, banks.** Table with Approve and Suspend. Suspend asks once and says: "Their portal closes. The AI keeps handling their cases."
**Admin, activity.** One live list across banks.
**Admin, failures.** First a sentence: "4 repeated events ignored. 11 missed events recovered. 2 unanswered requests found, none sent twice." Then the list with what happened and what the system did about it.
**Admin, cost.** Total, average per case, a table by purpose and by case.

## Behaviour
- Poll every 3 seconds while a run is active. Update in place, never jump or flash. New rows fade in over 150ms. Respect reduced motion.
- Loading: grey placeholder lines in the shape of the content. Empty: one sentence on what will appear here. Error: what went wrong and a Retry button.
- Everything works with the keyboard, with a visible focus ring. Text contrast at least 4.5:1.
- Put page, run and tab in the URL, so a link opens the same view.

## Words
Short, active, plain. "Froze 30,000 Tk at Doel Wallet", not "Freeze action executed". Names for states: Checking, Acting, Waiting, Closed. Outcomes: Recovered, Partly recovered, Lost, Not a theft, Duplicate, Released, Freeze kept. Write amounts in the Bangladeshi way: `1,20,000 Tk` (`Intl.NumberFormat('en-IN')`).

# 0075 — `plural` filter: the word form for a number, picked by the player

- Status: Proposed (2026-12-25; built, waiting for the owner's choice of the syntax)
- Date: 2026-12-25
- Builds on: [0054](0054-device-dynamic-values.md), [0057](0057-host-lists-for-on-device-data.md)

## Context

The address book showed "1 contacts" (T-065). The count of a host list exists only on the phone, so the server cannot
choose the word. Two texts with `showIf.host` cover English by hand; Polish has three forms and a rule on the last digits.

## Decision

1. A filter: `{{x | plural:'pl':'kontakt':'kontakty':'kontaktów'}}`. It gives the word only; the number is a binding of
   its own, so it keeps its `round` or `number` format and its place in the sentence.
2. The language is written in the filter. A screen has no language setting, and the phone's language says nothing about
   the language the text is written in.
3. `Plurals` in `protocol` holds the CLDR cardinal rules as data. The server evaluates them for its own values; the
   renderer compiles the same rules into float expressions and a `TextLookup` for `values.*` and `host.*`.
4. The number is rounded half up and its sign ignored. CLDR's separate forms for fractions and for whole millions in
   Spanish, French, Italian and Portuguese ("un million **de** …") are left out.
5. The number of forms is checked when the screen is saved, and the message names the forms and example numbers.

Rejected: a `plurals` table per screen (longer for the common single use; it can be added later as another argument) and
ICU messages (a second template language inside the first).

## Consequences

- No request and no SDK change: apps already installed show the forms.
- A new language is one line in `Plurals` plus a line in `PluralsTest`; the renderer needs nothing.
- Each `plural` on a device value adds a few float expressions to the document. Do not put it in every row of a long list.

## How to verify it still holds

`PluralsTest` (rules), `DataBindingTest` (server values), `PluralsPlayerTest` (the real player shows the server's form for
every rule and 31 numbers, and changes it in place).

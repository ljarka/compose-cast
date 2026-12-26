# T-103 — Plural forms for on-device counts

Status: done · Roadmap: I3 (gap from T-065) · Module: protocol, sdk-server, server-admin, server-app, compat-tests

## Goal
A screen can write "1 contact" / "2 contacts" (and Polish "1 kontakt / 2 kontakty / 5 kontaktów")
from an on-device count such as `{{host.contacts__count}}`.

## Why
The Address-book list shows "1 contacts". Two texts with `showIf.host` cover English only by hand.

## Design

A `plurals` table on the screen and `{{x | plural:<name>}}`, chosen by the owner: [ADR 0075](../decisions/0075-plural-forms-picked-on-the-device.md).
Rules: `Plurals` (`protocol`). On the device: `render/PluralTexts.kt` (`sdk-server`). Format and languages:
[screen-json-format.md](../screen-json-format.md).

## Not done

- **Not yet tried on a phone**: on the demo screen `dynamic`, press + and - in "Plural forms"; in the address book, add
  the first contact.
- The Address-book app has its own copy of the list screen: put the filter there with its next change (T-065).

# T-103 — Plural forms for on-device counts

Status: needs design detail · Roadmap: I3 (gap from T-065) · Module: protocol, sdk-server

## Goal
A screen can write "1 contact" / "2 contacts" (and Polish "1 kontakt / 2 kontakty / 5 kontaktów")
from an on-device count such as `{{host.contacts__count}}`.

## Why
The Address-book list shows "1 contacts". Two texts with `showIf.host` cover English only by hand.

## To design
Binding syntax for the forms, which languages' rules it covers, and whether the RC player can pick
the form itself (no request). Read the sources before deciding (rule 3).

# T-101 — One password for the whole server

Status: done · Roadmap: components (owner request) ·
Depends on: T-100 · Module: protocol, server-app, server-admin, app-shell

## Goal

A locked server gives no app content without its password; the Preview app asks for it when it connects.

## Design

`PasswordGate.kt`, `ServerPassword.kt` (was `PlayPassword.kt`), `ServerPasswordScreen`. Decision:
[ADR 0069](../decisions/0069-server-password.md).

## Done when

- A phone connects by typing the password or by a QR code that carries it; without it every app route is 401.

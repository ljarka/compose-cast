# T-080 — The screen AI learns from its fixed mistakes (lessons approved by people)

Status: done · Roadmap: showcase follow-up of T-079 (owner request 2026-12-17) · Module: server-store, server-admin, server-app, app-authoring

## Goal

When the screen AI fixes one of its own refused answers, it proposes a short lesson so the mistake
does not come back; the person who created the screen approves it; approved lessons go into every
screen prompt. Decision: [ADR 0050](../decisions/0050-ai-lessons-approved-by-people.md).

## Owner requirements (2026-12-17)

- When the error comes from the protocol, the AI suggests a **protocol change** (not applied).
- Lessons are **visible in Settings** and **approved by the person who creates the screen**.
- At most **20**; when full, the **least used** is replaced; each lesson counts **when it was used**
  and **how well it worked**.

## Done

- `server-store`: `ai_lessons` (schema v6), `AiLessonStore` (add with pending cap, approve with the
  least-used eviction, `recordUse`, `countOccurrence`, delete); `AiLessonStoreTest`.
- `server-admin`: `AiLessons.kt` (error signatures from validator paths, the lesson prompt,
  `learnFromFix`, `recordLessonUses`, prompt section); `screenAiTurn` adds approved lessons and
  counts uses; the phone chat creates lessons after a fix and shows the A2UI lesson card
  (`lesson_approve` / `lesson_dismiss`, `POST …/lessons/{id}/approve|dismiss`); Settings → AI lessons
  (editors approve/delete). Tests: `AiLessonsTest`, `MobileApiTest`, `SettingsPagesTest`, Playwright.
- `app-authoring`: `ChatEvent.Lesson`, `AuthoringApi.lesson`; `AuthoringControllerTest`.

## Follow-ups

- [T-081](T-081-numbers-in-value-fields.md): the protocol changes the first real errors asked for.
- The editor chat could create lessons too if its history moved to the server.

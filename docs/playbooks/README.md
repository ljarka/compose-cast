# Playbooks

Step-by-step procedures for recurring tasks. Follow them instead of improvising; if a step is
wrong or missing, fix the playbook in the same change.

| Playbook | When |
|---|---|
| [add-component.md](add-component.md) | Adding a component to the screen DSL |
| [add-template.md](add-template.md) | Adding an app template (whole app, T-030) |
| [upgrade-remote-compose.md](upgrade-remote-compose.md) | Bumping `androidx.compose.remote` |
| [upgrade-dependencies.md](upgrade-dependencies.md) | Bumping Compose, Kotlin, Ktor, AGP, … |
| [verify-on-emulator.md](verify-on-emulator.md) | Checking a change in the real app (clicking: Maestro flows in `app-template/maestro/`) |
| [install-server.md](install-server.md) | Installing the server on a VPS from the published image (users), release mechanics (maintainers) |
| [new-app-repository.md](new-app-repository.md) | Starting a product app in its own repository (server + Android: Hello World template or zero-code) |
| [maven-repository.md](maven-repository.md) | Setting up / maintaining the Reposilite Maven repository on the VPS (owner) |
| [build-screen-in-admin.md](build-screen-in-admin.md) | Building a screen in the admin's visual editor without JSON (owners; agents: the acceptance test) |
| [preview-app.md](preview-app.md) | The compose-cast Preview app: using it, release signing secrets (owner), checking it on the emulator |
| [cold-read-test.md](cold-read-test.md) | Checking that a fresh agent can continue from the docs alone |

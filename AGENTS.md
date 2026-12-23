## Agent skills

### Issue tracker

Issues and specs live as markdown files under `.scratch/<feature-slug>/`. See `docs/agents/issue-tracker.md`.

### Triage labels

The canonical triage labels are `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, and `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

This is a single-context repo: use the root `GLOSSARY.md` and `docs/adr/`. See `docs/agents/domain.md`.

### Android app delivery

When preparing an APK for the user, ask whether they are near home or away from home. If they are near home, offer to install the APK on their phone using USB or wireless debugging. If they are away, provide the Python APK download server link instead.

# 04: Codex quota view

**What to build:** The app queries each Codex credential's quota and shows remaining windows and reset times, including unavailable and error states.

**Blocked by:** 03: Server health and credential overview

**Status:** ready-for-agent

- [ ] The app identifies Codex credentials from the management credential list.
- [ ] The app queries each account's Codex usage through the credential-aware management API flow.
- [ ] The app displays available quota windows, remaining percentage or equivalent, and reset time.
- [ ] Internal upstream endpoint changes, missing fields, and failed queries result in a clear unavailable state.
- [ ] The quota query does not invoke inference or clear CLIProxyAPI cooldown state.

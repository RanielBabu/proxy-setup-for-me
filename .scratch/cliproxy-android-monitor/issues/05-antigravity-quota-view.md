# 05: Antigravity quota view

**What to build:** The app queries each Antigravity credential's Gemini quota and shows remaining fractions, windows, and reset times, including partial or unavailable results.

**Blocked by:** 03: Server health and credential overview

**Status:** ready-for-agent

- [ ] The app identifies Antigravity credentials and their project context.
- [ ] The app queries the provider-specific quota summary through the credential-aware management API flow.
- [ ] The app displays Gemini quota groups, remaining fractions, windows, and reset times when supplied.
- [ ] Partial provider responses do not appear as complete quota data.
- [ ] Missing project data, upstream changes, and failed queries result in a clear unavailable state.

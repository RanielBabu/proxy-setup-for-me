# 05: Antigravity quota view

**What to build:** The app queries each Antigravity credential's Gemini quota and shows remaining fractions, windows, and reset times, including partial or unavailable results.

**Blocked by:** 03: Server health and credential overview

**Status:** done

- [x] The app identifies Antigravity credentials and their project context.
- [x] The app queries the provider-specific quota summary through the credential-aware management API flow.
- [x] The app displays Gemini quota groups, remaining fractions, windows, and reset times when supplied.
- [x] Partial provider responses do not appear as complete quota data.
- [x] Missing project data, upstream changes, and failed queries result in a clear unavailable state.

## Comments

- Quota requests now include the Antigravity Hub authorization placeholder and user agent, and fall back across the current Management Center host list when a host fails or omits Gemini data. Disabled credentials are skipped with an explicit reason; enable an account in CLIProxyAPI to query its quota.

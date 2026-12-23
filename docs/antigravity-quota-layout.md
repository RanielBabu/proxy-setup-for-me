# Antigravity quota row layout issue

## Symptom

On the dashboard, an Antigravity credential's quota label, percentage, and progress bar could appear above that credential's provider and account header. The quota row and header still belonged to the same credential card. Codex cards did not show the same ordering problem.

## Investigation

The header was declared before the provider quota details in the card's `Column`, including in the revision before disabled credentials were collapsed. The collapse changed the outer credential list from one loop into active and disabled groups; it did not directly reverse the card's child order.

The repeated credential cards and nested quota rows were emitted without stable Compose keys. The screen also updates credentials and quota data asynchronously, and credentials can move as the displayed lists are updated. With positional matching, Compose could retain a layout node from another position. Antigravity's asynchronously populated group rows made the misplaced content visible.

Adding clipping and removing the card's alpha graphics layer did not resolve the issue. Those changes were insufficient because they did not give repeated items stable identity.

## Fix

- Key credential cards by `authIndex`, falling back to credential name and then display identity.
- Key quota rows by provider-specific quota identity.
- Split the card header and quota details into separately keyed composables, preserving their explicit header-then-details order.
- Keep all returned provider credentials visible on the dashboard; Codex and Antigravity retain their provider-specific quota details.

The debug APK built successfully after the fix. The user confirmed that the updated APK displays the Antigravity quota rows below their account headers.

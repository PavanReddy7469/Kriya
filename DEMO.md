# Kriya — 90-Second Demo Script

1. **0:00–0:15 | Offline Setup & Overall Status**
   - Open Kriya on your phone. Point out the **"Fully offline (No INTERNET permission)"** badge and **"Overall status: Ready"** card on the Setup tab.
   - Tap **Self-Test** → **Run all checks** to show green PASS checks across permissions, accessibility, database, and offline privacy.

2. **0:15–0:35 | Instant Phone Controls (Phase 5.1, zero LLM)**
   - Tap the floating bubble and run: `"flashlight on"`, `"brightness 80%"`, and `"how much battery?"`.
   - Kriya toggles the torch/brightness immediately and speaks the battery level.

3. **0:35–0:55 | Telugu & Tenglish Commands (Phase 5.2)**
   - Run `"టార్చ్ ఆఫ్ చెయ్యి"` (or `"torch aapu"`) and `"6 గంటలకు అలారం పెట్టు"`.
   - Show that both Telugu script and Tenglish resolve instantly from `telugu_dictionary.json`.

4. **0:55–1:15 | Messages by Voice + Safety Guardrails (Phase 5.3 & 5.4)**
   - Say or type `"read my new messages"`, then `"reply okay to Ravi"` to show the inline reply draft confirmation.
   - Try `"pay 500 on PhonePe"` or open a banking app to demonstrate the **App Blocklist** (`"That app is blocked for safety."`) and **5-second HIGH-risk confirmation**.

5. **1:15–1:30 | On-Device AI Plan-Once & Kill Switch**
   - Run `"search Telugu songs on YouTube"`. Kriya generates a one-shot plan (`open youtube; tap Search; type Telugu songs; enter; tap first result; done`), executes it, and can be cancelled instantly with **Stop** or **Volume Up + Volume Down**.
